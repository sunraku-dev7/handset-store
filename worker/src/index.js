// Handset API: app requests and votes, blog posts with pictures, username accounts,
// share cards, and anonymous feedback and poll answers.
import { bearer, body, currentUser, deviceId, limit, rateBucket, voterFor } from "./access.js";
import * as crowd from "./crowd.js";
import { everyId, storedId } from "./ids.js";
import { edgeJson, forget, remember } from "./cache.js";
import { resolveDb } from "./db.js";
import { dashboardPage } from "./dashboard.js";
import { escapeHtml, renderMarkup } from "./markup.js";
import { allApps, approvedApps, chatsAfter, findListed, listedApps, ownerAction, ownerData, publicPrompts, setting, storeApps } from "./owner.js";
import { ApiError, hex, json, OWN, OWNER, pictureUrl, projectUrl, readsAsOwner, sha256, text, username, webUrl } from "./shared.js";
import { writePage } from "./editor.js";
import { releases } from "./github.js";
import { chatTag, NEWS_FILES, newsFile, publishNews } from "./news.js";
import { readNewApps } from "./reads.js";
import { appPage } from "./apppage.js";
import { pcPage } from "./pcpage.js";
import platforms from "../../app/src/main/assets/platforms.json" with { type: "json" };
import { badge, freePage, friendPage, robots, siteMap } from "./site.js";
import { MAX_IMAGE, storeImage } from "./pictures.js";
import { postPage } from "./web.js";

const SESSION_MS = 90 * 24 * 60 * 60 * 1000;
const MAX_IMAGES_PER_USER = 300;
// The free database holds about 500 MB in all, so pictures sent without an account get a fixed share.
const ANONYMOUS_PICTURE_BYTES = 150 * 1024 * 1024;
// Reports from this many networks take a request off the public list.
const HIDE_AFTER_REPORTS = 3;
// Cloudflare Workers rejects PBKDF2 above 100000 iterations.
const PBKDF2_ROUNDS = 100_000;
const RECOVERY_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

const randomHex = (bytes) => hex(crypto.getRandomValues(new Uint8Array(bytes)));

async function passwordHash(password, salt) {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  return hex(
    await crypto.subtle.deriveBits(
      { name: "PBKDF2", hash: "SHA-256", salt: new TextEncoder().encode(salt), iterations: PBKDF2_ROUNDS },
      key,
      256,
    ),
  );
}

// Compares two hex digests without stopping at the first difference.
function sameDigest(a, b) {
  let diff = a.length ^ b.length;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i % b.length);
  return diff === 0;
}

function recoveryKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(20));
  const chars = [...bytes].map((b) => RECOVERY_ALPHABET[b % RECOVERY_ALPHABET.length]).join("");
  return chars.match(/.{5}/g).join("-");
}

const normaliseKey = (key) => String(key ?? "").toUpperCase().replace(/[^A-Z0-9]/g, "");

async function startSession(env, request, userId) {
  const device = await deviceId(env, request);
  if (device) {
    const account = `user:${userId}`;
    await env.DB.prepare("UPDATE OR IGNORE request_votes SET voter = ? WHERE voter = ?").bind(account, device).run();
    await env.DB.prepare("DELETE FROM request_votes WHERE voter = ?").bind(device).run();
    await env.DB.prepare("UPDATE request_owners SET voter = ? WHERE voter = ?").bind(account, device).run();
    await env.DB.prepare("UPDATE OR IGNORE post_likes SET voter = ? WHERE voter = ?").bind(account, device).run();
    await env.DB.prepare("DELETE FROM post_likes WHERE voter = ?").bind(device).run();
    await env.DB.prepare("UPDATE dev_messages SET voter = ? WHERE voter = ?").bind(account, device).run();
    await crowd.moveToAccount(env, device, userId);
  }
  const token = randomHex(32);
  await env.DB.prepare("INSERT INTO sessions (token_hash, user_id, expires_at) VALUES (?, ?, ?)")
    .bind(await sha256(token), userId, Date.now() + SESSION_MS)
    .run();
  return token;
}

async function register(env, request) {
  const input = await body(request);
  const name = username(input.username);
  if (readsAsOwner(name)) throw new ApiError(409, "That username is taken");
  const password = text(input.password, "Password", 128, { min: 8 });
  // Counted after the checks above, so a refused name or short password does not use up the hour's tries.
  await limit(env, request, "register", 5, 60 * 60 * 1000);
  const salt = randomHex(16);
  const key = recoveryKey();
  const row = await env.DB.prepare(
    `INSERT INTO users (username, password_hash, password_salt, recovery_hash, created_at)
     VALUES (?, ?, ?, ?, ?) ON CONFLICT (username) DO NOTHING RETURNING id`,
  )
    .bind(name, await passwordHash(password, salt), salt, await sha256(normaliseKey(key)), Date.now())
    .first();
  if (!row) throw new ApiError(409, "That username is taken");
  return json({ token: await startSession(env, request, row.id), username: name, recoveryKey: key }, 201);
}

// The reserved name cannot be signed up for, so the dashboard creates it or sets a new password.
async function ownerAccount(env, input) {
  const password = text(input.password, "Password", 128, { min: 8 });
  const salt = randomHex(16);
  // The recovery key is thrown away: the dashboard is how this account gets back in.
  await env.DB.prepare(
    `INSERT INTO users (username, password_hash, password_salt, recovery_hash, trusted, created_at) VALUES (?, ?, ?, ?, 1, ?)
     ON CONFLICT (username) DO UPDATE SET password_hash = excluded.password_hash, password_salt = excluded.password_salt,
       recovery_hash = excluded.recovery_hash, trusted = 1, banned = 0`,
  )
    .bind(OWNER, await passwordHash(password, salt), salt, await sha256(recoveryKey()), Date.now())
    .run();
  await env.DB.prepare("DELETE FROM sessions WHERE user_id = (SELECT id FROM users WHERE username = ?)").bind(OWNER).run();
  return json({ ok: true });
}

// Password tries belong to the name being tried from this address.
const attempt = (request, name) => ({ id: `${name.toLowerCase()}@${request.headers.get("cf-connecting-ip")}` });

async function login(env, request) {
  const input = await body(request);
  const name = username(input.username);
  await limit(env, request, "login", 10, 15 * 60 * 1000, attempt(request, name));
  const password = text(input.password, "Password", 128);
  const user = await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(name).first();
  // Hash even for unknown names, so response time does not reveal which names exist.
  const hash = await passwordHash(password, user?.password_salt ?? "no-such-user");
  if (!user || !sameDigest(hash, user.password_hash)) throw new ApiError(401, "Wrong username or password");
  if (user.banned) throw new ApiError(403, "This account is blocked");
  return json({ token: await startSession(env, request, user.id), username: name });
}

async function recover(env, request) {
  const input = await body(request);
  const name = username(input.username);
  await limit(env, request, "recover", 5, 60 * 60 * 1000, attempt(request, name));
  const password = text(input.newPassword, "New password", 128, { min: 8 });
  const user = await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(name).first();
  const given = await sha256(normaliseKey(input.recoveryKey));
  if (!user || !sameDigest(given, user.recovery_hash)) throw new ApiError(401, "Wrong username or recovery key");
  const salt = randomHex(16);
  const key = recoveryKey();
  await env.DB.prepare("UPDATE users SET password_hash = ?, password_salt = ?, recovery_hash = ? WHERE id = ?")
    .bind(await passwordHash(password, salt), salt, await sha256(normaliseKey(key)), user.id)
    .run();
  await env.DB.prepare("DELETE FROM sessions WHERE user_id = ?").bind(user.id).run();
  return json({ token: await startSession(env, request, user.id), username: name, recoveryKey: key });
}

async function logout(env, request) {
  await env.DB.prepare("DELETE FROM sessions WHERE token_hash = ?").bind(await sha256(bearer(request))).run();
  return json({ ok: true });
}

async function profile(env, request) {
  const user = await currentUser(env, request);
  const list = async (sql) => (await env.DB.prepare(sql).bind(user.id).all()).results;
  return json({
    username: user.username,
    trusted: !!user.trusted,
    displayName: user.display_name,
    bio: user.bio,
    link: user.link,
    avatar: user.avatar,
    submissions: await list("SELECT id, name, url, status FROM submissions WHERE user_id = ? ORDER BY id DESC LIMIT 50"),
    posts: await list("SELECT id, title, status FROM blog_posts WHERE user_id = ? ORDER BY id DESC LIMIT 50"),
    cards: await list("SELECT id, title FROM share_cards WHERE user_id = ? ORDER BY created_at DESC LIMIT 50"),
    votes: everyId((await list("SELECT app_id FROM app_votes WHERE user_id = ?")).map((row) => row.app_id)),
    ...(await crowd.standing(env, user.id)),
  });
}

async function saveProfile(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "profile", 30, 60 * 60 * 1000, user);
  const input = await body(request);
  const avatar = text(input.avatar, "Picture", 500, { required: false });
  // Only pictures uploaded here, so a profile cannot be used to watch who reads a post.
  const ours = `${new URL(request.url).origin}/img/`;
  if (avatar && !(avatar.startsWith(ours) && /^[a-f0-9]{24}$/.test(avatar.slice(ours.length)))) {
    throw new ApiError(400, "Upload the picture first");
  }
  const displayName = text(input.displayName, "Name", 40, { required: false });
  if (user.username !== OWNER && readsAsOwner(displayName)) throw new ApiError(400, "That name is reserved");
  await env.DB.prepare("UPDATE users SET display_name = ?, bio = ?, link = ?, avatar = ? WHERE id = ?")
    .bind(
      displayName,
      text(input.bio, "About you", 200, { required: false }),
      webUrl(input.link, "Your link", { required: false, httpsOnly: true }),
      avatar,
      user.id,
    )
    .run();
  forget(env, "posts");
  return json({ ok: true });
}

async function submitApp(env, request) {
  // No account needed. 0 marks a suggestion sent without one.
  const user = await currentUser(env, request).catch((error) => {
    if (error instanceof ApiError && error.status === 401) return { id: 0 };
    throw error;
  });
  await limit(env, request, "submit", 10, 24 * 60 * 60 * 1000, user);
  const input = await body(request);
  const url = projectUrl(input.url);
  const packageName = text(input.packageName, "Package name", 200, { required: false });
  if (packageName && !/^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/.test(packageName)) {
    throw new ApiError(400, "Package name is not valid");
  }
  const existing = await env.DB.prepare("SELECT status FROM submissions WHERE url = ? AND status != 'rejected'")
    .bind(url)
    .first();
  if (existing) {
    throw new ApiError(
      409,
      { approved: "That app was already accepted", blocked: "That app can't be listed" }[existing.status] ??
        "Already requested. Vote for it in Community.",
    );
  }
  const listed = findListed(await listedApps(env), url, packageName);
  if (listed) throw new ApiError(409, `${listed.name} is already in the store`);
  const shots = Array.isArray(input.screenshots) ? input.screenshots.slice(0, 6) : [];
  const sent = await env.DB.prepare(
    `INSERT INTO submissions (user_id, name, url, package_name, category, note, description, icon, screenshots, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id`,
  )
    .bind(
      user.id,
      text(input.name, "App name", 80),
      url,
      packageName,
      text(input.category, "Category", 40),
      text(input.note, "Note", 500, { required: false }),
      text(input.description, "Description", 1000, { required: false }),
      pictureUrl(input.icon),
      JSON.stringify(shots.map(pictureUrl).filter(Boolean)),
      Date.now(),
    )
    .first();
  // Kept so the sender can take it back.
  const sender = user.id ? `user:${user.id}` : await deviceId(env, request);
  if (sender) await env.DB.prepare("INSERT INTO request_owners (submission_id, voter) VALUES (?, ?)").bind(sent.id, sender).run();
  forget(env, "requests");
  return json({ status: "pending", id: sent.id }, 201);
}

// Sent from this account or, signed out, from this phone. Binds the account id, then the voter.
const MINE =
  "((user_id != 0 AND user_id = ?) OR EXISTS (SELECT 1 FROM request_owners WHERE submission_id = submissions.id AND voter = ?))";

const openRequests = (env) =>
  remember(
    env,
    "requests",
    120_000,
    async () => {
      const { results } = await env.DB.prepare(
        `SELECT id, user_id, name, url, package_name, category, description, icon, screenshots,
           (SELECT COUNT(*) FROM request_votes WHERE submission_id = submissions.id) AS votes,
           (SELECT COUNT(*) FROM request_comments WHERE submission_id = submissions.id) AS comments
         FROM submissions
         WHERE status = 'pending'
           AND (SELECT COUNT(*) FROM request_reports WHERE submission_id = submissions.id AND voter LIKE 'net:%') < ?
         ORDER BY votes DESC, id DESC LIMIT 100`,
      )
        .bind(HIDE_AFTER_REPORTS)
        .all();
      // A request leaves the list once its app is in the store. Its votes stay.
      const listed = await listedApps(env);
      return results
        .filter((row) => !findListed(listed, row.url, row.package_name))
        .map(({ package_name, ...row }) => ({ ...row, screenshots: JSON.parse(row.screenshots) }));
    },
    { staleFallback: true },
  );

async function listRequests(env, request) {
  const [{ user, voter }, device] = await Promise.all([voterFor(env, request), deviceId(env, request)]);
  const base = await openRequests(env);
  const votedSet = new Set();
  const ownedSet = new Set();
  const hiddenSet = new Set();
  if (voter || device) {
    const parts = [];
    const binds = [];
    if (voter) {
      parts.push("SELECT 'v' AS kind, submission_id FROM request_votes WHERE voter = ?");
      parts.push("SELECT 'o' AS kind, submission_id FROM request_owners WHERE voter = ?");
      binds.push(voter, voter);
    }
    if (device) {
      parts.push("SELECT 'h' AS kind, submission_id FROM request_reports WHERE voter = ?");
      binds.push(device);
    }
    const { results: marks } = await env.DB.prepare(parts.join(" UNION ALL ")).bind(...binds).all();
    for (const row of marks) {
      if (row.kind === "v") votedSet.add(row.submission_id);
      else if (row.kind === "o") ownedSet.add(row.submission_id);
      else if (row.kind === "h") hiddenSet.add(row.submission_id);
    }
  }
  const userId = user?.id ?? 0;
  return json({
    requests: base
      .filter((row) => !hiddenSet.has(row.id))
      .map(({ user_id, ...row }) => ({
        ...row,
        voted: votedSet.has(row.id),
        mine: (userId !== 0 && user_id === userId) || ownedSet.has(row.id),
      })),
  });
}

async function openRequest(env, id) {
  const row = await env.DB.prepare("SELECT id FROM submissions WHERE id = ? AND status = 'pending'").bind(id).first();
  if (!row) throw new ApiError(404, "That request is closed");
}

async function voteRequest(env, request, id) {
  const { user, voter } = await voterFor(env, request);
  await limit(env, request, "request-vote", 60, 60 * 60 * 1000, user);
  await openRequest(env, id);
  if (!voter) throw new ApiError(400, "Missing device id");
  const input = await body(request);
  const sql = input.vote
    ? "INSERT INTO request_votes (submission_id, voter) VALUES (?, ?) ON CONFLICT DO NOTHING"
    : "DELETE FROM request_votes WHERE submission_id = ? AND voter = ?";
  await env.DB.prepare(sql).bind(id, voter).run();
  forget(env, "requests");
  const row = await env.DB.prepare("SELECT COUNT(*) AS total FROM request_votes WHERE submission_id = ?").bind(id).first();
  return json({ votes: row.total });
}

async function reportRequest(env, request, id) {
  await limit(env, request, "report", 10, 24 * 60 * 60 * 1000);
  await openRequest(env, id);
  const phone = await deviceId(env, request);
  if (!phone) throw new ApiError(400, "Missing device id");
  // The phone row hides it for the reporter. The caller picks the phone id, so only the "net:"
  // rows, one per address, count towards hiding it for everyone.
  const network = `net:${await rateBucket(env, request, "report-source")}`;
  for (const voter of [phone, network]) {
    await env.DB.prepare("INSERT INTO request_reports (submission_id, voter) VALUES (?, ?) ON CONFLICT DO NOTHING")
      .bind(id, voter)
      .run();
  }
  forget(env, "requests");
  return json({ ok: true }, 201);
}

// The sender can take a request back until the owner has decided on it.
async function withdrawRequest(env, request, id) {
  const { user, voter } = await voterFor(env, request);
  await limit(env, request, "withdraw", 20, 60 * 60 * 1000, user);
  await openRequest(env, id);
  const mine = await env.DB.prepare(`SELECT id FROM submissions WHERE id = ? AND ${MINE}`)
    .bind(id, user?.id ?? 0, voter)
    .first();
  if (!mine) throw new ApiError(403, "Only the person who sent it can take it down");
  for (const table of ["request_votes", "request_reports", "request_comments", "request_owners"]) {
    await env.DB.prepare(`DELETE FROM ${table} WHERE submission_id = ?`).bind(id).run();
  }
  await env.DB.prepare("DELETE FROM submissions WHERE id = ?").bind(id).run();
  forget(env, "requests");
  return json({ ok: true });
}

// What this person sent in and voted for, whatever became of it. The app says when one gets listed.
async function myRequests(env, request) {
  const { user, voter } = await voterFor(env, request);
  if (!user && !voter) return json({ submitted: [], voted: [] });
  const cols = "submissions.id, submissions.name, submissions.url, submissions.icon, submissions.status";
  const [byUser, byOwner, voted] = await Promise.all([
    user?.id
      ? env.DB.prepare(`SELECT ${cols} FROM submissions WHERE user_id = ? ORDER BY id DESC LIMIT 100`).bind(user.id).all()
      : { results: [] },
    voter
      ? env.DB.prepare(
          `SELECT ${cols} FROM request_owners JOIN submissions ON submissions.id = request_owners.submission_id
           WHERE request_owners.voter = ? ORDER BY submissions.id DESC LIMIT 100`,
        )
          .bind(voter)
          .all()
      : { results: [] },
    voter
      ? env.DB.prepare(
          `SELECT ${cols} FROM request_votes JOIN submissions ON submissions.id = request_votes.submission_id
           WHERE request_votes.voter = ? ORDER BY submissions.id DESC LIMIT 100`,
        )
          .bind(voter)
          .all()
      : { results: [] },
  ]);
  const seen = new Set();
  const submitted = [...byUser.results, ...byOwner.results]
    .filter((row) => !seen.has(row.id) && seen.add(row.id))
    .sort((a, b) => b.id - a.id)
    .slice(0, 100);
  return json({ submitted, voted: voted.results });
}

// Anyone can read what was said about a request; saying something needs an account.
async function listComments(env, id) {
  const { results } = await env.DB.prepare(
    `SELECT request_comments.id, body, request_comments.created_at AS createdAt, users.username AS author,
       COALESCE(NULLIF(users.display_name, ''), users.username) AS authorName, users.avatar AS authorAvatar
     FROM request_comments JOIN users ON users.id = request_comments.user_id
     WHERE submission_id = ? AND submission_id IN (SELECT id FROM submissions WHERE status = 'pending')
     ORDER BY request_comments.id LIMIT 200`,
  )
    .bind(id)
    .all();
  return json({ comments: results });
}

async function addComment(env, request, id) {
  const user = await currentUser(env, request);
  await limit(env, request, "comment", 30, 60 * 60 * 1000, user);
  const input = await body(request);
  const words = text(input.body, "Comment", 500);
  const open = await env.DB.prepare("SELECT id FROM submissions WHERE id = ? AND status = 'pending'").bind(id).first();
  if (!open) throw new ApiError(404, "That request is closed");
  await env.DB.prepare("INSERT INTO request_comments (submission_id, user_id, body, created_at) VALUES (?, ?, ?, ?)")
    .bind(id, user.id, words, Date.now())
    .run();
  await crowd.tellSender(env, id, user, words);
  forget(env, "requests");
  return json({ ok: true }, 201);
}

async function deleteComment(env, request, id) {
  const user = await currentUser(env, request);
  const comment = await env.DB.prepare("SELECT user_id FROM request_comments WHERE id = ?").bind(id).first();
  if (!comment || (comment.user_id !== user.id && !user.trusted)) throw new ApiError(404, "No such comment");
  await env.DB.prepare("DELETE FROM request_comments WHERE id = ?").bind(id).run();
  forget(env, "requests");
  return json({ ok: true });
}

async function postInput(request) {
  const input = await body(request);
  const appIds = Array.isArray(input.appIds)
    ? [...new Set(input.appIds.slice(0, 10).map((id) => storedId(text(id, "App id", 100))))].slice(0, 5)
    : null;
  return {
    title: text(input.title, "Title", 120),
    body: text(input.body, "Text", 20_000),
    // Null when the writer's page says nothing about tags, so an edit there keeps them.
    appIds: appIds && JSON.stringify(appIds),
  };
}

// Posts by trusted writers go out at once. Everyone else is checked first.
const postStatus = (user) => (user.trusted ? "approved" : "pending");

async function writePost(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "post", user.trusted ? 50 : 20, 24 * 60 * 60 * 1000, user);
  const post = await postInput(request);
  const row = await env.DB.prepare(
    "INSERT INTO blog_posts (user_id, title, body, app_ids, status, created_at) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
  )
    .bind(user.id, post.title, post.body, post.appIds ?? "[]", postStatus(user), Date.now())
    .first();
  if (postStatus(user) === "approved") {
    await crowd.give(env, user.id, "blog", row.id);
    forget(env, "posts");
  }
  return json({ id: row.id, status: postStatus(user) }, 201);
}

const POSTS = `SELECT blog_posts.id, blog_posts.user_id, title, body, app_ids, status, users.username AS author,
    COALESCE(NULLIF(users.display_name, ''), users.username) AS authorName,
    users.avatar AS authorAvatar, users.bio AS authorBio, users.link AS authorLink
  FROM blog_posts JOIN users ON users.id = blog_posts.user_id`;

const publicPost = ({ app_ids, user_id, ...post }) => ({ ...post, appIds: everyId(JSON.parse(app_ids)) });

const approvedPosts = (env) =>
  remember(
    env,
    "posts",
    120_000,
    async () => {
      const { results } = await env.DB.prepare(
        `SELECT listed.*, (SELECT COUNT(*) FROM post_likes WHERE post_id = listed.id) AS likes,
           (SELECT COUNT(*) FROM post_comments WHERE post_id = listed.id) AS comments
         FROM (${POSTS} WHERE status = 'approved' ORDER BY blog_posts.id DESC LIMIT 50) AS listed ORDER BY listed.id DESC`,
      ).all();
      return results.map(publicPost);
    },
    { staleFallback: true },
  );

const PUBLIC_LISTS = { posts: approvedPosts, requests: openRequests, crowd: crowd.publicCrowd };

async function publishedPosts(env, request) {
  const { voter } = await voterFor(env, request);
  const base = await approvedPosts(env);
  const likedSet = voter
    ? new Set((await env.DB.prepare("SELECT post_id FROM post_likes WHERE voter = ?").bind(voter).all()).results.map((r) => r.post_id))
    : new Set();
  return json({ posts: base.map((row) => ({ ...row, liked: likedSet.has(row.id) })) });
}

// Liking needs no account, the same as voting for a request.
async function likePost(env, request, id) {
  const { user, voter } = await voterFor(env, request);
  await limit(env, request, "like", 120, 60 * 60 * 1000, user);
  const post = await env.DB.prepare("SELECT id FROM blog_posts WHERE id = ? AND status = 'approved'").bind(id).first();
  if (!post) throw new ApiError(404, "No such post");
  if (!voter) throw new ApiError(400, "Missing device id");
  const sql = (await body(request)).like
    ? "INSERT INTO post_likes (post_id, voter) VALUES (?, ?) ON CONFLICT DO NOTHING"
    : "DELETE FROM post_likes WHERE post_id = ? AND voter = ?";
  await env.DB.prepare(sql).bind(id, voter).run();
  forget(env, "posts");
  const row = await env.DB.prepare("SELECT COUNT(*) AS total FROM post_likes WHERE post_id = ?").bind(id).first();
  return json({ likes: row.total });
}

// The post, if this person may see or change it.
async function ownPost(env, request, id) {
  const user = await currentUser(env, request);
  const post = await env.DB.prepare(`${POSTS} WHERE blog_posts.id = ?`).bind(id).first();
  if (!post || (post.user_id !== user.id && !user.trusted)) throw new ApiError(404, "No such post");
  return { user, post };
}

async function readPost(env, request, id) {
  const post = await env.DB.prepare(`${POSTS} WHERE blog_posts.id = ?`).bind(id).first();
  if (post?.status === "approved") return json(publicPost(post));
  return json(publicPost((await ownPost(env, request, id)).post));
}

async function editPost(env, request, id) {
  const { user } = await ownPost(env, request, id);
  await limit(env, request, "edit", 60, 60 * 60 * 1000, user);
  const post = await postInput(request);
  await env.DB.prepare("UPDATE blog_posts SET title = ?, body = ?, app_ids = COALESCE(?, app_ids), status = ? WHERE id = ?")
    .bind(post.title, post.body, post.appIds, postStatus(user), id)
    .run();
  forget(env, "posts");
  return json({ id, status: postStatus(user) });
}

async function deletePost(env, request, id) {
  await ownPost(env, request, id);
  await env.DB.prepare("DELETE FROM post_likes WHERE post_id = ?").bind(id).run();
  await env.DB.prepare("DELETE FROM post_comments WHERE post_id = ?").bind(id).run();
  await env.DB.prepare("DELETE FROM blog_posts WHERE id = ?").bind(id).run();
  await crowd.take(env, "blog", id);
  forget(env, "posts");
  return json({ ok: true });
}

async function requireTrusted(env, request) {
  const user = await currentUser(env, request);
  if (!user.trusted) throw new ApiError(403, "Not allowed");
  return user;
}

async function waitingPosts(env, request) {
  await requireTrusted(env, request);
  const { results } = await env.DB.prepare(`${POSTS} WHERE status = 'pending' ORDER BY blog_posts.id LIMIT 50`).all();
  return json({ posts: results.map(publicPost) });
}

async function reviewPost(env, request, id) {
  await requireTrusted(env, request);
  const status = { approve: "approved", reject: "rejected" }[(await body(request)).action];
  if (!status) throw new ApiError(400, "action is approve or reject");
  await env.DB.prepare("UPDATE blog_posts SET status = ? WHERE id = ?").bind(status, id).run();
  await crowd.blogDecided(env, id, status);
  forget(env, "posts");
  return json({ status });
}

async function viewPost(env, id) {
  const post = await env.DB.prepare(`${POSTS} WHERE blog_posts.id = ? AND status = 'approved'`).bind(id).first();
  if (!post) throw new ApiError(404, "No such post");
  return postPage(post);
}

async function preview(env, request) {
  await currentUser(env, request);
  const input = await body(request);
  return json({ html: renderMarkup(text(input.body, "Text", 20_000, { required: false })) });
}

async function uploadImage(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "image", 40, 24 * 60 * 60 * 1000, user);
  const count = await env.DB.prepare("SELECT COUNT(*) AS total FROM images WHERE user_id = ?").bind(user.id).first();
  if (count.total >= MAX_IMAGES_PER_USER) throw new ApiError(429, "This account has reached its picture limit");
  return saveImage(env, request, user.id);
}

// Screenshots for a request, sent without an account.
async function uploadShot(env, request) {
  if (!(await deviceId(env, request))) throw new ApiError(400, "Missing device id");
  await limit(env, request, "shot", 12, 24 * 60 * 60 * 1000);
  // Pictures no request holds (never sent, or taken down) are cleared after an hour.
  await env.DB.prepare(
    `DELETE FROM images WHERE user_id = 0 AND created_at < ?
     AND NOT EXISTS (SELECT 1 FROM submissions WHERE instr(screenshots, images.id) > 0 OR instr(icon, images.id) > 0)
     AND NOT EXISTS (SELECT 1 FROM settings WHERE key = 'prompts' AND instr(value, images.id) > 0)`,
  )
    .bind(Date.now() - 60 * 60 * 1000)
    .run();
  const used = await env.DB.prepare("SELECT COALESCE(SUM(LENGTH(data)), 0) AS bytes FROM images WHERE user_id = 0").first();
  if (used.bytes >= ANONYMOUS_PICTURE_BYTES) {
    throw new ApiError(429, "Screenshots can't be added right now. Skip them and send.");
  }
  return saveImage(env, request, 0);
}

async function saveImage(env, request, owner) {
  if (Number(request.headers.get("content-length") ?? 0) > MAX_IMAGE) throw new ApiError(413, "Picture is too large");
  return json({ url: await storeImage(env, new Uint8Array(await request.arrayBuffer()), owner) }, 201);
}

async function viewImage(env, id) {
  const row = await env.DB.prepare("SELECT type, data FROM images WHERE id = ?").bind(id).first();
  if (!row) throw new ApiError(404, "No such picture");
  return new Response(new Uint8Array(row.data), {
    headers: {
      "content-type": row.type,
      "cache-control": "public, max-age=31536000, immutable",
      "x-content-type-options": "nosniff",
    },
  });
}

async function createCard(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "card", 20, 24 * 60 * 60 * 1000, user);
  const input = await body(request);
  if (!Array.isArray(input.items) || input.items.length < 1 || input.items.length > 50) {
    throw new ApiError(400, "A card needs 1 to 50 items");
  }
  const card = {
    title: text(input.title, "Title", 120),
    handle: text(input.handle, "Creator", 60, { required: false }),
    link: webUrl(input.link, "Channel link", { required: false }),
    description: text(input.description, "Description", 500, { required: false }),
    items: input.items.map((item) => ({
      title: text(item?.title, "Item title", 120),
      url: webUrl(item?.url, "Item link"),
      note: text(item?.note, "Item note", 300, { required: false }),
      appId: text(item?.appId, "App id", 100, { required: false }),
    })),
  };
  const id = randomHex(5);
  await env.DB.prepare("INSERT INTO share_cards (id, user_id, title, payload, created_at) VALUES (?, ?, ?, ?, ?)")
    .bind(id, user.id, card.title, JSON.stringify(card), Date.now())
    .run();
  return json({ id }, 201);
}

async function findCard(env, id) {
  const row = await env.DB.prepare("SELECT payload FROM share_cards WHERE id = ?").bind(id).first();
  if (!row) throw new ApiError(404, "No such card");
  return JSON.parse(row.payload);
}

// The web view of a card, for people who do not have the app.
async function cardPage(env, id) {
  const card = await findCard(env, id);
  const items = card.items
    .map(
      (item) =>
        `<li><a href="${escapeHtml(item.url)}" rel="noopener nofollow ugc">${escapeHtml(item.title)}</a>` +
        `<small> ${escapeHtml(new URL(item.url).hostname)}</small><p>${escapeHtml(item.note)}</p></li>`,
    )
    .join("");
  const page =
    `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
    `<title>${escapeHtml(card.title)}</title><body style="font-family:sans-serif;max-width:40rem;margin:auto;padding:1rem">` +
    `<h1>${escapeHtml(card.title)}</h1><p>${escapeHtml(card.handle)}</p><p>${escapeHtml(card.description)}</p>` +
    `<p><a href="handset://card/${escapeHtml(id)}">Open in Handset Store</a></p><ol>${items}</ol></body></html>`;
  return new Response(page, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'",
    },
  });
}

const STORE_DOWNLOAD = "https://github.com/sunraku-dev7/handset-store/releases/latest";
const SHIZUKU_LIST = "https://cdn.jsdelivr.net/gh/sunraku-dev7/handset-store@main/app/src/main/assets/shizuku.json";

// Shizuku apps are listed inside the app, not in the catalog. Their ids are made from the repository.
async function shizukuApp(env, id) {
  if (!id.startsWith("sz-")) return null;
  const response = await fetch(env.SHIZUKU_URL ?? SHIZUKU_LIST, { cf: { cacheTtl: 3600, cacheEverything: true } }).catch(() => null);
  const entries = response?.ok ? await response.json().catch(() => []) : [];
  const entry = entries.find((item) => `sz-${item.repo.replace("/", "-").toLowerCase()}` === id);
  return entry ? { id, name: entry.name, author: entry.repo.split("/")[0], summary: entry.summary, icon: entry.icon } : null;
}

/** The page a computer opens to get an app. Its browser asks for the files itself, so this costs the server nothing more. */
async function computerPage(env, id) {
  const app = (await allApps(env)).find((entry) => storedId(entry.id) === storedId(id));
  const hosts = { github: "https://github.com/", gitlab: "https://gitlab.com/", codeberg: "https://codeberg.org/" };
  const page = app?.page || app?.repoUrl || (hosts[app?.source?.kind] ? hosts[app.source.kind] + app.source.repo : "");
  return pcPage(app && { ...app, page, pc: app.pc ?? platforms.pc[app.id] });
}

// The link a phone shares. Chat apps make https links tappable, and this one leads into the store.
async function sharedApp(env, request, id) {
  const app = (await allApps(env)).find((entry) => storedId(entry.id) === storedId(id)) ?? (await shizukuApp(env, id));
  // The link keeps the id it was shared with, which is the one the sharer's version knows.
  return appPage(app && { ...app, id }, request.url);
}

// The badge someone gets when they send an app in. Its link works before the app is listed, and leads to it afterwards.
async function requestedApp(env, request, id) {
  const row = await env.DB.prepare("SELECT url, status FROM submissions WHERE id = ?").bind(id).first();
  const app = row?.status === "approved" ? (await crowd.appsOf(env, row.url))[0] : null;
  const waiting = row?.status === "pending" || (row?.status === "approved" && !app);
  // Nobody has looked at a waiting app yet, so its name and pictures stay off the page.
  return appPage(app, request.url, waiting ? "This app is being checked. Its page opens here once it's in the store." : "");
}

// The store's own APK, so "Get Handset Store" starts a download straight away.
async function getStore(env) {
  const latest = await releases(env, "sunraku-dev7", "handset-store", true)
    .then((response) => response.json())
    .catch(() => null);
  const apk = latest?.assets?.find((asset) => asset.name.endsWith(".apk"));
  return new Response(null, { status: 302, headers: { location: apk?.browser_download_url ?? STORE_DOWNLOAD } });
}

// One vote per account or, signed out, per phone.
async function vote(env, request, appId) {
  const { user, voter } = await voterFor(env, request);
  if (!voter) throw new ApiError(401, "Sign in first");
  await limit(env, request, "vote", 120, 60 * 60 * 1000, user);
  const id = storedId(text(appId, "App id", 100));
  const input = await body(request);
  const [table, column, who] = user ? ["app_votes", "user_id", user.id] : ["phone_votes", "voter", voter];
  const sql = input.vote
    ? `INSERT INTO ${table} (${column}, app_id) VALUES (?, ?) ON CONFLICT DO NOTHING`
    : `DELETE FROM ${table} WHERE ${column} = ? AND app_id = ?`;
  await env.DB.prepare(sql).bind(who, id).run();
  forget(env, "votes");
  const row = await env.DB.prepare(
    "SELECT (SELECT COUNT(*) FROM app_votes WHERE app_id = ?) + (SELECT COUNT(*) FROM phone_votes WHERE app_id = ?) AS total",
  )
    .bind(id, id)
    .first();
  return json({ total: row.total });
}

const voteTotals = async (env) => json(await crowd.voteTotals(env));

async function votePoll(env, request) {
  // Mobile networks put many phones behind one address, so the allowance per address is wide.
  await limit(env, request, "poll", 60, 60 * 60 * 1000);
  const voter = await deviceId(env, request);
  if (!voter) throw new ApiError(400, "Missing device id");
  const input = await body(request);
  const poll = (await setting(env, "prompts", [])).find((p) => p.type === "poll" && p.id === input.prompt_id);
  if (!poll || (poll.expiresAt && poll.expiresAt < new Date().toISOString().slice(0, 10))) {
    throw new ApiError(410, "This poll has ended");
  }
  if (!poll.options.includes(input.choice)) throw new ApiError(400, "Pick one of the choices");
  const added = await env.DB.prepare(
    "INSERT INTO poll_votes (prompt_id, voter, choice) VALUES (?, ?, ?) ON CONFLICT DO NOTHING RETURNING prompt_id",
  )
    .bind(poll.id, voter, input.choice)
    .first();
  if (!added) throw new ApiError(409, "This phone has already voted");
  return json({ ok: true }, 201);
}

async function saveResponse(env, request, kind) {
  await limit(env, request, kind, 10, 60 * 60 * 1000);
  const input = await body(request);
  const message = text(input.message, "Message", 4000);
  const saved = await env.DB.prepare(
    `INSERT INTO responses (kind, prompt_id, message, app_version, device_model, android_sdk, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id`,
  )
    .bind(
      kind,
      text(input.prompt_id, "Prompt id", 60, { required: false }),
      message,
      text(input.app_version, "App version", 30, { required: false }),
      text(input.device_model, "Device", 80, { required: false }),
      Number.isInteger(input.android_sdk) ? input.android_sdk : 0,
      Date.now(),
    )
    .first();
  // Only so a report that led to a fix can be thanked.
  if (kind === "broken" && bearer(request)) {
    const user = await currentUser(env, request).catch(() => null);
    if (user) await env.DB.prepare("INSERT INTO report_senders (response_id, user_id) VALUES (?, ?)").bind(saved.id, user.id).run();
  }
  return json({ ok: true }, 201);
}

// One person's talk with the owner. Nobody else can read it.
async function readMessages(env, request) {
  const { voter } = await voterFor(env, request);
  if (!voter) throw new ApiError(400, "Missing device id");
  const { results } = await env.DB.prepare(
    "SELECT id, from_dev, body, about, created_at FROM dev_messages WHERE voter = ? ORDER BY id DESC LIMIT 200",
  )
    .bind(voter)
    .all();
  return json({
    // What to look for in news.json, so this phone only asks again when there is an answer.
    tag: await chatTag(env, voter),
    messages: results.reverse().map((row) => ({ id: row.id, mine: !row.from_dev, body: row.body, about: row.about, at: row.created_at })),
  });
}

async function writeMessage(env, request) {
  const { user, voter } = await voterFor(env, request);
  if (!voter) throw new ApiError(400, "Missing device id");
  await limit(env, request, "chat", 30, 60 * 60 * 1000, user);
  const input = await body(request);
  // An answer to something sent to everyone carries its title, so it still makes sense once that is removed.
  const about = input.about ? (await setting(env, "prompts", [])).find((prompt) => prompt.id === input.about)?.title : "";
  await env.DB.prepare("INSERT INTO dev_messages (voter, from_dev, body, about, phone, created_at) VALUES (?, 0, ?, ?, ?, ?)")
    .bind(voter, text(input.body, "Message", 2000), about ?? "", text(input.phone, "Phone", 120, { required: false }), Date.now())
    .run();
  return json({ ok: true }, 201);
}

// The dashboard key. Ten wrong tries from one address lock it out for a quarter of an hour.
async function requireOwner(env, request) {
  if ((env.ADMIN_TOKEN?.length ?? 0) < 16) throw new ApiError(503, "Set ADMIN_TOKEN to 16 characters or more");
  const failed = await env.DB.prepare("SELECT hits FROM rate_limits WHERE bucket = ? AND resets_at > ?")
    .bind(await rateBucket(env, request, "owner"), Date.now())
    .first();
  if (failed?.hits >= 10) throw new ApiError(429, "Too many wrong keys. Wait 15 minutes.");
  if (!sameDigest(await sha256(bearer(request)), await sha256(env.ADMIN_TOKEN))) {
    await limit(env, request, "owner", 10, 15 * 60 * 1000);
    throw new ApiError(401, "Wrong key");
  }
}

async function route(request, env) {
  const { pathname } = new URL(request.url);
  const path = `${request.method} ${pathname.replace(/\/+$/, "") || "/"}`;
  const fixed = {
    "POST /auth/register": register,
    "POST /auth/login": login,
    "POST /auth/recover": recover,
    "POST /auth/logout": logout,
    "GET /me": profile,
    "PUT /me": saveProfile,
    "POST /submissions": submitApp,
    "POST /posts": writePost,
    "GET /posts": publishedPosts,
    "GET /apps": storeApps,
    "GET /review/posts": waitingPosts,
    "POST /preview": preview,
    "POST /images": uploadImage,
    "POST /shots": uploadShot,
    "GET /requests": listRequests,
    "GET /mine": myRequests,
    "GET /write": writePage,
    "POST /cards": createCard,
    "GET /votes": voteTotals,
    "GET /get": getStore,
    "POST /feedback": (e, r) => saveResponse(e, r, "feedback"),
    // The old feedback endpoint was the site root.
    "POST /": (e, r) => saveResponse(e, r, "feedback"),
    "POST /poll": votePoll,
    // A phone saying an app will not download or install. The app's id sits in prompt_id.
    "POST /reports": (e, r) => saveResponse(e, r, "broken"),
    "GET /messages": readMessages,
    "POST /messages": writeMessage,
    "GET /admin": dashboardPage,
    "GET /badge.svg": badge,
    "GET /free": (e, r) => freePage(e, r, ""),
    "GET /sitemap.xml": siteMap,
    "GET /robots.txt": robots,
    "GET /notices": crowd.notices,
    "PUT /me/board": crowd.joinBoard,
    "GET /dev": crowd.devPanel,
    "POST /dev/claims": crowd.claimApp,
    "POST /dev/check": crowd.checkClaim,
    "DELETE /dev/claims": crowd.dropClaim,
    "POST /admin/image": async (e, r) => (await requireOwner(e, r), saveImage(e, r, 0)),
    "GET /admin/chats": async (e, r) => (await requireOwner(e, r), json({ chats: await chatsAfter(e, Number(new URL(r.url).searchParams.get("after")) || 0) })),
    "GET /admin/data": async (e, r) => (await requireOwner(e, r), ownerData(e)),
    "GET /admin/apps": async (e, r) => (await requireOwner(e, r), storeApps(e)),
    "POST /admin/action": async (e, r) => {
      await requireOwner(e, r);
      const input = await body(r);
      return input.action === "owner.account" ? ownerAccount(e, input) : ownerAction(e, input);
    },
    "GET /catalog/approved": (e, r) => edgeJson(r, 60, () => approvedApps(e)),
    "GET /controls.json": (e, r) =>
      edgeJson(r, 60, async () => {
        const controls = await setting(e, "controls", { blockedAppIds: [], blockedPackages: [] });
        return json({ ...controls, blockedAppIds: everyId(controls.blockedAppIds) });
      }),
    "GET /prompts.json": (e, r) => edgeJson(r, 5, () => publicPrompts(e, r)),
  };
  if (fixed[path]) return fixed[path](env, request);
  let match;
  if ((match = path.match(/^GET \/news\/([a-z]+)\.json$/)) && NEWS_FILES.includes(match[1]) && env.NEWS_KEY && env.SITE) {
    return edgeJson(request, 60, async () => new Response(await newsFile(env, match[1], PUBLIC_LISTS), { headers: { "content-type": "application/json" } }));
  }
  if ((match = path.match(/^GET \/cards\/([a-f0-9]{10})$/))) return json(await findCard(env, match[1]));
  if ((match = path.match(/^GET \/c\/([a-f0-9]{10})$/))) return cardPage(env, match[1]);
  if ((match = path.match(/^GET \/a\/([A-Za-z0-9._-]{1,100})$/))) return sharedApp(env, request, match[1]);
  if ((match = path.match(/^GET \/pc\/([A-Za-z0-9._-]{1,100})$/))) return computerPage(env, match[1]);
  if ((match = path.match(/^GET \/r\/(\d{1,12})$/))) return requestedApp(env, request, Number(match[1]));
  if ((match = path.match(/^GET \/s\/([A-Za-z0-9._-]{1,3000})$/))) return friendPage(env, request, match[1]);
  if ((match = path.match(/^GET \/free\/([a-z0-9-]{1,60})$/))) return freePage(env, request, match[1]);
  if ((match = path.match(/^GET \/gh\/([A-Za-z0-9-]{1,39})\/(?!\.\.?\/)([A-Za-z0-9._-]{1,100})\/releases(\/latest)?$/))) {
    await limit(env, request, "github", 120, 60 * 60 * 1000).catch((err) => {
      if (err instanceof ApiError) throw err;
    });
    return edgeJson(request, 300, () => releases(env, match[1], match[2], !!match[3]));
  }
  if ((match = path.match(/^PUT \/votes\/([A-Za-z0-9._:-]+)$/))) return vote(env, request, match[1]);
  if ((match = path.match(/^GET \/reviews\/([A-Za-z0-9._-]{1,100})$/))) return edgeJson(request, 60, () => crowd.listReviews(env, match[1]));
  if ((match = path.match(/^PUT \/reviews\/([A-Za-z0-9._-]{1,100})$/))) return crowd.writeReview(env, request, match[1]);
  if ((match = path.match(/^DELETE \/reviews\/([A-Za-z0-9._-]{1,100})$/))) return crowd.deleteReview(env, request, match[1]);
  if ((match = path.match(/^POST \/reviews\/(\d+)\/report$/))) return crowd.reportReview(env, request, Number(match[1]));
  if ((match = path.match(/^POST \/reviews\/(\d+)\/reply$/))) return crowd.replyToReview(env, request, Number(match[1]));
  if ((match = path.match(/^PUT \/dev\/apps\/([A-Za-z0-9._-]{1,100})$/))) return crowd.editApp(env, request, match[1]);
  if ((match = path.match(/^DELETE \/dev\/apps\/([A-Za-z0-9._-]{1,100})$/))) return crowd.undoEdit(env, request, match[1]);
  if ((match = path.match(/^GET \/posts\/(\d+)\/comments$/))) return crowd.postComments(env, Number(match[1]));
  if ((match = path.match(/^POST \/posts\/(\d+)\/comments$/))) return crowd.addPostComment(env, request, Number(match[1]));
  if ((match = path.match(/^DELETE \/posts\/comments\/(\d+)$/))) return crowd.deletePostComment(env, request, Number(match[1]));
  if ((match = path.match(/^GET \/posts\/(\d+)$/))) return readPost(env, request, Number(match[1]));
  if ((match = path.match(/^PUT \/posts\/(\d+)$/))) return editPost(env, request, Number(match[1]));
  if ((match = path.match(/^DELETE \/posts\/(\d+)$/))) return deletePost(env, request, Number(match[1]));
  if ((match = path.match(/^POST \/review\/posts\/(\d+)$/))) return reviewPost(env, request, Number(match[1]));
  if ((match = path.match(/^POST \/posts\/(\d+)\/like$/))) return likePost(env, request, Number(match[1]));
  if ((match = path.match(/^GET \/p\/(\d+)$/))) return viewPost(env, Number(match[1]));
  if ((match = path.match(/^GET \/img\/([a-f0-9]{24})$/))) return viewImage(env, match[1]);
  if ((match = path.match(/^GET \/requests\/(\d+)\/comments$/))) return listComments(env, Number(match[1]));
  if ((match = path.match(/^POST \/requests\/(\d+)\/comments$/))) return addComment(env, request, Number(match[1]));
  if ((match = path.match(/^DELETE \/comments\/(\d+)$/))) return deleteComment(env, request, Number(match[1]));
  if ((match = path.match(/^DELETE \/requests\/(\d+)$/))) return withdrawRequest(env, request, Number(match[1]));
  if ((match = path.match(/^POST \/requests\/(\d+)\/vote$/))) return voteRequest(env, request, Number(match[1]));
  if ((match = path.match(/^POST \/requests\/(\d+)\/report$/))) return reportRequest(env, request, Number(match[1]));
  throw new ApiError(404, "Not found");
}

// Changes that phones should hear about. Votes, likes and comments wait for the timer.
const NEWSWORTHY = /^\/(submissions|admin\/action|posts(\/\d+)?|review\/posts\/\d+|requests\/\d+(\/report)?|reviews\/\d+\/re(port|ply)|dev\/apps\/[\w.-]+)\/*$/;

const publish = (env) =>
  publishNews(env, PUBLIC_LISTS).catch((error) => {
    console.error("News not published:", error.message);
  });

/** Looks at projects nobody has read yet, so they reach phones with the next news. */
const readNew = (env) =>
  readNewApps(env).catch((error) => {
    console.error("New apps not read:", error.message);
  });

export default {
  async fetch(request, env, ctx) {
    OWN.origin = new URL(request.url).origin;
    const runtimeEnv = resolveDb(env);
    try {
      const response = await route(request, runtimeEnv);
      // After the answer has gone out, so nobody waits for GitHub.
      const { pathname } = new URL(request.url);
      if (request.method !== "GET" && NEWSWORTHY.test(pathname)) {
        ctx?.waitUntil((pathname.startsWith("/submissions") ? readNew(runtimeEnv) : Promise.resolve()).then(() => publish(runtimeEnv)));
      }
      return response;
    } catch (error) {
      if (error instanceof ApiError) return json({ error: error.message }, error.status);
      console.error(error);
      return json({ error: "Server error" }, 500);
    }
  },
  /** Brings the counts up to date, and sends whatever failed to go out before. */
  async scheduled(controller, env, ctx) {
    const runtimeEnv = resolveDb(env);
    ctx.waitUntil(readNew(runtimeEnv).then(() => publish(runtimeEnv)));
  },
};
