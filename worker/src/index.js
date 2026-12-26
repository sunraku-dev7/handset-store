// Handset API: app requests and votes, blog posts with pictures, username accounts,
// share cards, and anonymous feedback and poll answers.
import { dashboardPage } from "./dashboard.js";
import { escapeHtml, renderMarkup } from "./markup.js";
import { approvedApps, ownerAction, ownerData, publicPrompts, setting, storeApps } from "./owner.js";
import { ApiError, hex, json, OWNER, projectUrl, readsAsOwner, sha256, text, username, webUrl } from "./shared.js";
import { writePage } from "./editor.js";
import { postPage } from "./web.js";

const SESSION_MS = 90 * 24 * 60 * 60 * 1000;
const MAX_BODY = 64 * 1024;
// A D1 row holds up to 2 MB. Editors shrink pictures well below this.
const MAX_IMAGE = 900 * 1024;
const MAX_IMAGES_PER_USER = 300;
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

async function body(request) {
  const raw = await request.text();
  if (raw.length > MAX_BODY) throw new ApiError(413, "Request is too large");
  try {
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) return parsed;
  } catch {
    // handled below
  }
  throw new ApiError(400, "Expected a JSON object");
}

// Only a salted hash of the address or account is stored.
const rateBucket = (env, request, action, who = request.headers.get("cf-connecting-ip") ?? "unknown") =>
  sha256(`${env.RATE_SALT ?? ""}:${action}:${who}`);

// With an account the allowance is that account's own, so people on one network do not use up each
// other's. The address keeps a five times wider ceiling, since anyone can make more accounts.
async function limit(env, request, action, max, windowMs, user) {
  const now = Date.now();
  await env.DB.prepare("DELETE FROM rate_limits WHERE resets_at < ?").bind(now).run();
  const count = async (bucket, allowed) => {
    const row = await env.DB.prepare(
      `INSERT INTO rate_limits (bucket, hits, resets_at) VALUES (?, 1, ?)
       ON CONFLICT (bucket) DO UPDATE SET hits = hits + 1 RETURNING hits`,
    )
      .bind(bucket, now + windowMs)
      .first();
    if (row.hits > allowed) throw new ApiError(429, "Too many requests. Try again later.");
  };
  if (user?.id) {
    await count(await rateBucket(env, request, action, `user:${user.id}`), max);
    max *= 5;
  }
  await count(await rateBucket(env, request, action), max);
}

// Votes made on the phone before signing in move to the account, so one person is counted once.
async function startSession(env, request, userId) {
  const device = await deviceId(env, request);
  if (device) {
    const account = `user:${userId}`;
    await env.DB.prepare("UPDATE OR IGNORE request_votes SET voter = ? WHERE voter = ?").bind(account, device).run();
    await env.DB.prepare("DELETE FROM request_votes WHERE voter = ?").bind(device).run();
    await env.DB.prepare("UPDATE request_owners SET voter = ? WHERE voter = ?").bind(account, device).run();
    await env.DB.prepare("UPDATE OR IGNORE post_likes SET voter = ? WHERE voter = ?").bind(account, device).run();
    await env.DB.prepare("DELETE FROM post_likes WHERE voter = ?").bind(device).run();
  }
  const token = randomHex(32);
  await env.DB.prepare("INSERT INTO sessions (token_hash, user_id, expires_at) VALUES (?, ?, ?)")
    .bind(await sha256(token), userId, Date.now() + SESSION_MS)
    .run();
  return token;
}

const bearer = (request) => request.headers.get("authorization")?.replace(/^Bearer /, "") ?? "";

async function currentUser(env, request) {
  const token = bearer(request);
  const user = token
    ? await env.DB.prepare(
        `SELECT users.id, users.username, users.trusted, users.display_name, users.bio, users.link, users.avatar FROM sessions JOIN users ON users.id = sessions.user_id
         WHERE token_hash = ? AND expires_at > ? AND banned = 0`,
      )
        .bind(await sha256(token), Date.now())
        .first()
    : null;
  if (!user) throw new ApiError(401, "Sign in first");
  return user;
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

async function login(env, request) {
  await limit(env, request, "login", 10, 15 * 60 * 1000);
  const input = await body(request);
  const name = username(input.username);
  const password = text(input.password, "Password", 128);
  const user = await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(name).first();
  // Hash even for unknown names, so response time does not reveal which names exist.
  const hash = await passwordHash(password, user?.password_salt ?? "no-such-user");
  if (!user || !sameDigest(hash, user.password_hash)) throw new ApiError(401, "Wrong username or password");
  if (user.banned) throw new ApiError(403, "This account is blocked");
  return json({ token: await startSession(env, request, user.id), username: name });
}

async function recover(env, request) {
  await limit(env, request, "recover", 5, 60 * 60 * 1000);
  const input = await body(request);
  const name = username(input.username);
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
    votes: (await list("SELECT app_id FROM app_votes WHERE user_id = ?")).map((row) => row.app_id),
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
  return json({ ok: true });
}

// Pictures shown to everyone may only come from the places the projects themselves live.
const PICTURE_HOSTS = [
  "github.com",
  "raw.githubusercontent.com",
  "avatars.githubusercontent.com",
  "user-images.githubusercontent.com",
  "gitlab.com",
  "codeberg.org",
  "f-droid.org",
];

function pictureUrl(value) {
  try {
    const url = new URL(String(value));
    return url.protocol === "https:" && PICTURE_HOSTS.includes(url.hostname) && url.href.length <= 500 ? url.href : "";
  } catch {
    return "";
  }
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
  return json({ status: "pending" }, 201);
}

// Voting and reporting need no account. The app sends a random id, and only a salted hash of it is stored.
async function deviceId(env, request) {
  const device = request.headers.get("x-device-id") ?? "";
  if (!/^[A-Za-z0-9-]{16,64}$/.test(device)) return "";
  return sha256(`${env.RATE_SALT ?? ""}:device:${device}`);
}

// A vote belongs to the account when signed in, otherwise to the phone.
async function voterFor(env, request) {
  const user = bearer(request) ? await currentUser(env, request) : null;
  return { user, voter: user ? `user:${user.id}` : await deviceId(env, request) };
}

// Sent from this account or, signed out, from this phone. Binds the account id, then the voter.
const MINE =
  "((user_id != 0 AND user_id = ?) OR EXISTS (SELECT 1 FROM request_owners WHERE submission_id = submissions.id AND voter = ?))";

async function listRequests(env, request) {
  const { user, voter } = await voterFor(env, request);
  const { results } = await env.DB.prepare(
    `SELECT id, name, url, category, description, icon, screenshots,
       (SELECT COUNT(*) FROM request_votes WHERE submission_id = submissions.id) AS votes,
       (SELECT COUNT(*) FROM request_comments WHERE submission_id = submissions.id) AS comments,
       EXISTS (SELECT 1 FROM request_votes WHERE submission_id = submissions.id AND voter = ?) AS voted,
       ${MINE} AS mine
     FROM submissions
     WHERE status = 'pending'
       AND (SELECT COUNT(*) FROM request_reports WHERE submission_id = submissions.id AND voter LIKE 'net:%') < ?
       AND NOT EXISTS (SELECT 1 FROM request_reports WHERE submission_id = submissions.id AND voter = ?)
     ORDER BY votes DESC, id DESC LIMIT 100`,
  )
    .bind(voter, user?.id ?? 0, voter, HIDE_AFTER_REPORTS, await deviceId(env, request))
    .all();
  return json({
    requests: results.map((row) => ({
      ...row,
      voted: !!row.voted,
      mine: !!row.mine,
      screenshots: JSON.parse(row.screenshots),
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
  return json({ ok: true });
}

// What this person sent in and voted for, whatever became of it. The app says when one gets listed.
async function myRequests(env, request) {
  const { user, voter } = await voterFor(env, request);
  const list = async (where, ...values) => {
    const sql = `SELECT id, name, url, icon, status FROM submissions WHERE ${where} ORDER BY id DESC LIMIT 100`;
    return (await env.DB.prepare(sql).bind(...values).all()).results;
  };
  return json({
    submitted: await list(MINE, user?.id ?? 0, voter),
    voted: await list("id IN (SELECT submission_id FROM request_votes WHERE voter = ?)", voter),
  });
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
  return json({ ok: true }, 201);
}

async function deleteComment(env, request, id) {
  const user = await currentUser(env, request);
  const comment = await env.DB.prepare("SELECT user_id FROM request_comments WHERE id = ?").bind(id).first();
  if (!comment || (comment.user_id !== user.id && !user.trusted)) throw new ApiError(404, "No such comment");
  await env.DB.prepare("DELETE FROM request_comments WHERE id = ?").bind(id).run();
  return json({ ok: true });
}

async function postInput(request) {
  const input = await body(request);
  const appIds = Array.isArray(input.appIds) ? input.appIds.slice(0, 5).map((id) => text(id, "App id", 100)) : null;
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
  return json({ id: row.id, status: postStatus(user) }, 201);
}

const POSTS = `SELECT blog_posts.id, blog_posts.user_id, title, body, app_ids, status, users.username AS author,
    COALESCE(NULLIF(users.display_name, ''), users.username) AS authorName,
    users.avatar AS authorAvatar, users.bio AS authorBio, users.link AS authorLink
  FROM blog_posts JOIN users ON users.id = blog_posts.user_id`;

const publicPost = ({ app_ids, user_id, ...post }) => ({ ...post, appIds: JSON.parse(app_ids) });

async function publishedPosts(env, request) {
  const { voter } = await voterFor(env, request);
  const { results } = await env.DB.prepare(
    `SELECT listed.*, (SELECT COUNT(*) FROM post_likes WHERE post_id = listed.id) AS likes,
       EXISTS (SELECT 1 FROM post_likes WHERE post_id = listed.id AND voter = ?) AS liked
     FROM (${POSTS} WHERE status = 'approved' ORDER BY blog_posts.id DESC LIMIT 50) AS listed ORDER BY listed.id DESC`,
  )
    .bind(voter)
    .all();
  return json({ posts: results.map((row) => ({ ...publicPost(row), liked: !!row.liked })) });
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
  return json({ id, status: postStatus(user) });
}

async function deletePost(env, request, id) {
  await ownPost(env, request, id);
  await env.DB.prepare("DELETE FROM post_likes WHERE post_id = ?").bind(id).run();
  await env.DB.prepare("DELETE FROM blog_posts WHERE id = ?").bind(id).run();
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

// The file's own first bytes decide its type, not what the sender claims.
function imageType(bytes) {
  const starts = (at, ...values) => values.every((value, i) => bytes[at + i] === value);
  if (starts(0, 0xff, 0xd8, 0xff)) return "image/jpeg";
  if (starts(0, 0x89, 0x50, 0x4e, 0x47)) return "image/png";
  if (starts(0, 0x52, 0x49, 0x46, 0x46) && starts(8, 0x57, 0x45, 0x42, 0x50)) return "image/webp";
  return "";
}

async function uploadImage(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "image", 40, 24 * 60 * 60 * 1000, user);
  if (Number(request.headers.get("content-length") ?? 0) > MAX_IMAGE) throw new ApiError(413, "Picture is too large");
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.length > MAX_IMAGE) throw new ApiError(413, "Picture is too large");
  const type = imageType(bytes);
  if (!type) throw new ApiError(400, "Use a JPEG, PNG or WebP picture");
  const count = await env.DB.prepare("SELECT COUNT(*) AS total FROM images WHERE user_id = ?").bind(user.id).first();
  if (count.total >= MAX_IMAGES_PER_USER) throw new ApiError(429, "This account has reached its picture limit");
  const id = randomHex(12);
  await env.DB.prepare("INSERT INTO images (id, user_id, type, data, created_at) VALUES (?, ?, ?, ?, ?)")
    .bind(id, user.id, type, bytes, Date.now())
    .run();
  return json({ url: `${new URL(request.url).origin}/img/${id}` }, 201);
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

async function vote(env, request, appId) {
  const user = await currentUser(env, request);
  await limit(env, request, "vote", 120, 60 * 60 * 1000, user);
  const id = text(appId, "App id", 100);
  const input = await body(request);
  const sql = input.vote
    ? "INSERT INTO app_votes (user_id, app_id) VALUES (?, ?) ON CONFLICT DO NOTHING"
    : "DELETE FROM app_votes WHERE user_id = ? AND app_id = ?";
  await env.DB.prepare(sql).bind(user.id, id).run();
  const row = await env.DB.prepare("SELECT COUNT(*) AS total FROM app_votes WHERE app_id = ?").bind(id).first();
  return json({ total: row.total });
}

async function voteTotals(env) {
  const { results } = await env.DB.prepare("SELECT app_id, COUNT(*) AS total FROM app_votes GROUP BY app_id").all();
  return json(Object.fromEntries(results.map((row) => [row.app_id, row.total])));
}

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
  await env.DB.prepare(
    `INSERT INTO responses (kind, prompt_id, message, app_version, device_model, android_sdk, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)`,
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
    "GET /requests": listRequests,
    "GET /mine": myRequests,
    "GET /write": writePage,
    "POST /cards": createCard,
    "GET /votes": voteTotals,
    "POST /feedback": (e, r) => saveResponse(e, r, "feedback"),
    // The old feedback endpoint was the site root.
    "POST /": (e, r) => saveResponse(e, r, "feedback"),
    "POST /poll": votePoll,
    // A phone saying an app will not download or install. The app's id sits in prompt_id.
    "POST /reports": (e, r) => saveResponse(e, r, "broken"),
    "GET /admin": dashboardPage,
    "GET /admin/data": async (e, r) => (await requireOwner(e, r), ownerData(e)),
    "GET /admin/apps": async (e, r) => (await requireOwner(e, r), storeApps(e)),
    "POST /admin/action": async (e, r) => {
      await requireOwner(e, r);
      const input = await body(r);
      return input.action === "owner.account" ? ownerAccount(e, input) : ownerAction(e, input);
    },
    "GET /catalog/approved": approvedApps,
    "GET /controls.json": async (e) => json(await setting(e, "controls", { blockedAppIds: [], blockedPackages: [] })),
    "GET /prompts.json": publicPrompts,
  };
  if (fixed[path]) return fixed[path](env, request);
  let match;
  if ((match = path.match(/^GET \/cards\/([a-f0-9]{10})$/))) return json(await findCard(env, match[1]));
  if ((match = path.match(/^GET \/c\/([a-f0-9]{10})$/))) return cardPage(env, match[1]);
  if ((match = path.match(/^PUT \/votes\/([A-Za-z0-9._:-]+)$/))) return vote(env, request, match[1]);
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

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (error) {
      if (error instanceof ApiError) return json({ error: error.message }, error.status);
      console.error(error);
      return json({ error: "Server error" }, 500);
    }
  },
};
