// What people do together: reviews, points, the weekly goal, comments on blogs, and the panel for
// developers. Reading stays cheap: phones get the totals from reviews.json (news.js), not from here.
import { body, currentUser, deviceId, limit, rateBucket, voterFor } from "./access.js";
import { forget, purgeEdge, remember } from "./cache.js";
import { everyId, storedId } from "./ids.js";
import { allApps, setting } from "./owner.js";
import { ApiError, cleanShots, json, pictureUrl, projectUrl, rawFiles, sha256, text, webUrl } from "./shared.js";

const DAY = 24 * 60 * 60 * 1000;
const HOUR = 60 * 60 * 1000;
// Reports from this many networks take a review off every phone.
const HIDE_AFTER_REPORTS = 3;
// More reviews than this in a day are welcome, but earn nothing, so nobody writes them for the points.
const REWARDED_REVIEWS = 5;
const POINTS = { review: 5, broken: 10, blog: 30, app: 50 };
export const LEVELS = [
  { from: 0, name: "Member" },
  { from: 50, name: "Helper" },
  { from: 250, name: "Expert" },
  { from: 750, name: "Guide" },
];
export const DEFAULT_GOAL = { target: 50 };

const levelOf = (points) => LEVELS.findLast((level) => points >= level.from).name;
const query = async (env, sql, ...values) => (await env.DB.prepare(sql).bind(...values).all()).results;
const one = (env, sql, ...values) => env.DB.prepare(sql).bind(...values).first();
const run = (env, sql, ...values) => env.DB.prepare(sql).bind(...values).run();

/** Monday 00:00 UTC of the week [now] falls in. Day 0 of the clock was a Thursday. */
export function weekStart(now = Date.now()) {
  const day = Math.floor(now / DAY);
  return (day - ((day + 3) % 7)) * DAY;
}

// ---- Points ----

export const give = (env, userId, kind, ref, now = Date.now()) =>
  run(env, "INSERT INTO points (user_id, kind, ref, points, created_at) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", userId, kind, String(ref), POINTS[kind], now);

export const take = (env, kind, ref) => run(env, "DELETE FROM points WHERE kind = ? AND ref = ?", kind, String(ref));

const accountOf = (voter) => (String(voter).startsWith("user:") ? Number(voter.slice(5)) : 0);

/** An account's points, level and place in this week's list. */
export async function standing(env, userId) {
  const [sums, board, goals, claims] = await Promise.all([
    one(env, "SELECT COALESCE(SUM(points), 0) AS points, COALESCE(SUM(CASE WHEN created_at >= ? THEN points END), 0) AS week FROM points WHERE user_id = ?", weekStart(), userId),
    one(env, "SELECT user_id FROM board_members WHERE user_id = ?", userId),
    one(env, "SELECT COUNT(*) AS total FROM badges WHERE user_id = ?", userId),
    one(env, "SELECT COUNT(*) AS total FROM dev_claims WHERE user_id = ?", userId),
  ]);
  return { points: sums.points, week: sums.week, level: levelOf(sums.points), onBoard: !!board, goals: goals.total, projects: claims.total };
}

export async function joinBoard(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "board", 30, HOUR, user);
  const sql = (await body(request)).show ? "INSERT INTO board_members (user_id) VALUES (?) ON CONFLICT DO NOTHING" : "DELETE FROM board_members WHERE user_id = ?";
  await run(env, sql, user.id);
  return json({ ok: true });
}

/** Called by the dashboard when a request is decided. Accepting one thanks whoever sent it. */
export async function requestDecided(env, id, status) {
  if (status !== "approved") return take(env, "app", id);
  const row = await one(
    env,
    "SELECT name, user_id, (SELECT voter FROM request_owners WHERE submission_id = submissions.id) AS voter FROM submissions WHERE id = ?",
    id,
  );
  const account = row?.user_id || accountOf(row?.voter);
  if (account) await give(env, account, "app", id);
}

export async function blogDecided(env, id, status) {
  if (status !== "approved") return take(env, "blog", id);
  const row = await one(env, "SELECT user_id FROM blog_posts WHERE id = ?", id);
  if (row) await give(env, row.user_id, "blog", id);
}

/** The owner fixed what was reported, so everyone who reported it from an account is thanked. */
export async function reportsWereRight(env, appId) {
  const rows = await query(
    env,
    `SELECT DISTINCT user_id FROM report_senders JOIN responses ON responses.id = response_id WHERE kind = 'broken' AND prompt_id = ?`,
    appId,
  );
  for (const row of rows) {
    await give(env, row.user_id, "broken", `${appId}:${new Date().toISOString().slice(0, 10)}`);
    await tell(env, `user:${row.user_id}`, "Your report helped", "The app you reported has been fixed. Thanks for telling us.");
  }
}

// ---- Things meant for one person ----

const noticeTag = async (env, voter) => (await sha256(`${env.RATE_SALT ?? ""}:note:${voter}`)).slice(0, 16);

async function tell(env, voter, title, words, link = "") {
  if (!voter) return;
  await run(env, "INSERT INTO notices (voter, title, body, link, created_at) VALUES (?, ?, ?, ?, ?)", voter, title.slice(0, 120), words.slice(0, 300), link, Date.now());
}

/** Tells phones, by a name that says nothing about the person, that there is something for them. */
export async function noticeTags(env) {
  const rows = await query(env, "SELECT voter, MAX(created_at) AS at FROM notices WHERE created_at > ? GROUP BY voter ORDER BY at DESC LIMIT 300", Date.now() - 14 * DAY);
  return Object.fromEntries(await Promise.all(rows.map(async (row) => [await noticeTag(env, row.voter), row.at])));
}

export async function notices(env, request) {
  const { voter } = await voterFor(env, request);
  if (!voter) throw new ApiError(400, "Missing device id");
  const rows = await query(env, "SELECT id, title, body, link, created_at AS at FROM notices WHERE voter = ? ORDER BY id DESC LIMIT 30", voter);
  return json({ tag: await noticeTag(env, voter), notices: rows });
}

/** Someone wrote under a request. Its sender hears about it, unless they wrote it themselves. */
export async function tellSender(env, requestId, writer, words) {
  const row = await one(
    env,
    "SELECT name, user_id, (SELECT voter FROM request_owners WHERE submission_id = submissions.id) AS voter FROM submissions WHERE id = ?",
    requestId,
  );
  const voter = row?.user_id ? `user:${row.user_id}` : row?.voter;
  if (voter && voter !== `user:${writer.id}`) {
    await tell(env, voter, `${writer.display_name || writer.username} wrote about ${row.name}`, words, "handset://requests");
  }
}

// ---- Votes ----

export const voteTotals = (env) =>
  remember(
    env,
    "votes",
    120_000,
    async () => {
      const rows = await query(
        env,
        "SELECT app_id, COUNT(*) AS total FROM (SELECT app_id FROM app_votes UNION ALL SELECT app_id FROM phone_votes) GROUP BY app_id",
      );
      return Object.fromEntries(rows.flatMap((row) => everyId([row.app_id]).map((id) => [id, row.total])));
    },
    { staleFallback: true },
  );

// ---- Reviews ----

const SHOWN = `status = 'shown' AND (SELECT COUNT(*) FROM review_reports WHERE review_id = reviews.id AND voter LIKE 'net:%') < ${HIDE_AFTER_REPORTS}`;
const REVIEW = `SELECT reviews.id, app_id, stars, reviews.body, version, reply, replied_at AS repliedAt, reviews.created_at AS at,
    COALESCE(NULLIF(users.display_name, ''), users.username, '') AS name, COALESCE(users.avatar, '') AS avatar,
    (SELECT COALESCE(SUM(points), 0) FROM points WHERE user_id = users.id) AS points
  FROM reviews LEFT JOIN users ON users.id = CASE WHEN reviews.voter LIKE 'user:%' THEN CAST(substr(reviews.voter, 6) AS INTEGER) END`;
const publicReview = ({ app_id, points, ...review }) => ({ ...review, level: review.name ? levelOf(points) : "" });

const reviewsThisWeek = async (env) => (await one(env, `SELECT COUNT(*) AS total FROM reviews WHERE created_at >= ? AND ${SHOWN}`, weekStart())).total;

// The phone only offers this for an app that is installed. That is checked there and not here, so a
// determined person can get round it; limits, reports and the dashboard deal with those.
export async function writeReview(env, request, appId) {
  const { user, voter } = await voterFor(env, request);
  if (!voter) throw new ApiError(400, "Missing device id");
  await limit(env, request, "review", 20, DAY, user);
  const input = await body(request);
  const id = storedId(appId);
  if (!Number.isInteger(input.stars) || input.stars < 1 || input.stars > 5) throw new ApiError(400, "Pick 1 to 5 stars");
  const words = text(input.body, "Review", 500, { required: false });
  if (/https?:\/\/|www\.|t\.me\//i.test(words)) throw new ApiError(400, "Reviews can't have links in them");
  const now = Date.now();
  const saved = await one(
    env,
    `INSERT INTO reviews (app_id, voter, stars, body, version, created_at) VALUES (?, ?, ?, ?, ?, ?)
     ON CONFLICT (app_id, voter) DO UPDATE SET
       reply = CASE WHEN body = excluded.body THEN reply ELSE '' END,
       stars = excluded.stars, body = excluded.body, version = excluded.version
     RETURNING id`,
    id,
    voter,
    input.stars,
    words,
    text(input.version, "Version", 40, { required: false }),
    now,
  );
  let reached = false;
  if (user) {
    const today = await one(env, "SELECT COUNT(*) AS total FROM points WHERE user_id = ? AND kind = 'review' AND created_at > ?", user.id, now - DAY);
    if (today.total < REWARDED_REVIEWS) await give(env, user.id, "review", saved.id);
    reached = await rewardGoal(env);
  }
  return json({ id: saved.id, tag: await noticeTag(env, voter), goalReached: reached }, 201);
}

/** Once the week's goal is met, everyone who reviewed something this week gets its badge. */
async function rewardGoal(env) {
  const { target } = await setting(env, "goal", DEFAULT_GOAL);
  if ((await reviewsThisWeek(env)) < target) return false;
  const week = weekStart();
  await run(
    env,
    `INSERT INTO badges (user_id, badge, created_at)
     SELECT DISTINCT CAST(substr(voter, 6) AS INTEGER), ?, ? FROM reviews WHERE created_at >= ? AND voter LIKE 'user:%' AND ${SHOWN}
     ON CONFLICT DO NOTHING`,
    `goal:${new Date(week).toISOString().slice(0, 10)}`,
    Date.now(),
    week,
  );
  return true;
}

export async function removeReview(env, id) {
  await run(env, "DELETE FROM review_reports WHERE review_id = ?", id);
  await run(env, "DELETE FROM reviews WHERE id = ?", id);
  await take(env, "review", id);
}

export async function deleteReview(env, request, appId) {
  const { user, voter } = await voterFor(env, request);
  await limit(env, request, "review-delete", 30, HOUR, user);
  const row = voter && (await one(env, "SELECT id FROM reviews WHERE app_id = ? AND voter = ?", storedId(appId), voter));
  if (!row) throw new ApiError(404, "No such review");
  await removeReview(env, row.id);
  return json({ ok: true });
}

export async function listReviews(env, appId) {
  const rows = await query(env, `${REVIEW} WHERE app_id = ? AND ${SHOWN} ORDER BY reviews.body = '', reviews.id DESC LIMIT 100`, storedId(appId));
  return json({ reviews: rows.map(publicReview) });
}

export async function reportReview(env, request, id) {
  await limit(env, request, "review-report", 20, DAY);
  const phone = await deviceId(env, request);
  if (!phone) throw new ApiError(400, "Missing device id");
  if (!(await one(env, "SELECT id FROM reviews WHERE id = ?", id))) throw new ApiError(404, "No such review");
  // The caller picks the phone id, so only the row per network counts towards hiding it.
  for (const voter of [phone, `net:${await rateBucket(env, request, "report-source")}`]) {
    await run(env, "INSERT INTO review_reports (review_id, voter) VALUES (?, ?) ON CONFLICT DO NOTHING", id, voter);
  }
  return json({ ok: true }, 201);
}

// ---- Comments on blogs ----

export async function postComments(env, postId) {
  const rows = await query(
    env,
    `SELECT post_comments.id, post_comments.body, post_comments.created_at AS createdAt, users.username AS author,
       COALESCE(NULLIF(users.display_name, ''), users.username) AS authorName, users.avatar AS authorAvatar
     FROM post_comments JOIN users ON users.id = post_comments.user_id
     WHERE post_id = ? AND post_id IN (SELECT id FROM blog_posts WHERE status = 'approved') ORDER BY post_comments.id LIMIT 200`,
    postId,
  );
  return json({ comments: rows });
}

export async function addPostComment(env, request, postId) {
  const user = await currentUser(env, request);
  await limit(env, request, "comment", 30, HOUR, user);
  const words = text((await body(request)).body, "Comment", 500);
  const post = await one(env, "SELECT title, user_id FROM blog_posts WHERE id = ? AND status = 'approved'", postId);
  if (!post) throw new ApiError(404, "No such post");
  await run(env, "INSERT INTO post_comments (post_id, user_id, body, created_at) VALUES (?, ?, ?, ?)", postId, user.id, words, Date.now());
  if (post.user_id !== user.id) {
    await tell(env, `user:${post.user_id}`, `${user.display_name || user.username} wrote about "${post.title}"`, words, `handset://post/${postId}`);
  }
  forget(env, "posts");
  return json({ ok: true }, 201);
}

export async function deletePostComment(env, request, id) {
  const user = await currentUser(env, request);
  const comment = await one(env, "SELECT user_id FROM post_comments WHERE id = ?", id);
  if (!comment || (comment.user_id !== user.id && !user.trusted)) throw new ApiError(404, "No such comment");
  await run(env, "DELETE FROM post_comments WHERE id = ?", id);
  forget(env, "posts");
  return json({ ok: true });
}

// ---- What every phone sees ----

// shortcut: reads every review each time it runs (every 10 minutes). Past some ten thousand reviews,
// keep the totals in a table instead.
export async function publicCrowd(env) {
  const week = weekStart();
  const [totals, latest, votes, goal, done, board] = await Promise.all([
    query(env, `SELECT app_id, COUNT(*) AS n, SUM(stars) AS sum FROM reviews WHERE ${SHOWN} GROUP BY app_id`),
    query(
      env,
      `SELECT * FROM (SELECT found.*, ROW_NUMBER() OVER (PARTITION BY app_id ORDER BY id DESC) AS place FROM (${REVIEW} WHERE reviews.body != '' AND ${SHOWN}) AS found)
       WHERE place <= 3 ORDER BY id DESC LIMIT 600`,
    ),
    voteTotals(env),
    setting(env, "goal", DEFAULT_GOAL),
    reviewsThisWeek(env),
    query(
      env,
      `SELECT COALESCE(NULLIF(users.display_name, ''), users.username) AS name, users.avatar, SUM(points.points) AS points,
         (SELECT SUM(points) FROM points WHERE user_id = users.id) AS ever
       FROM points JOIN board_members ON board_members.user_id = points.user_id JOIN users ON users.id = points.user_id
       WHERE points.created_at >= ? AND users.banned = 0 GROUP BY users.id ORDER BY points DESC, users.id LIMIT 10`,
      week,
    ),
  ]);
  const apps = {};
  for (const row of totals) for (const id of everyId([row.app_id])) apps[id] = { n: row.n, sum: row.sum, latest: [] };
  for (const { place, ...row } of latest) for (const id of everyId([row.app_id])) apps[id]?.latest.push(publicReview(row));
  return {
    apps,
    votes,
    goal: { target: goal.target, done, ends: week + 7 * DAY },
    board: board.map(({ ever, ...row }) => ({ ...row, level: levelOf(ever) })),
  };
}

// ---- Developers ----

const pageOf = (app) => {
  const { kind, repo, package: name } = app.source ?? {};
  const hosts = { github: "github.com", gitlab: "gitlab.com", codeberg: "codeberg.org" };
  const page = app.page || app.repoUrl || (hosts[kind] ? `https://${hosts[kind]}/${repo}` : name ? `https://f-droid.org/packages/${name}` : "");
  try {
    return projectUrl(page);
  } catch {
    return "";
  }
};

export const appsOf = async (env, url) => (await allApps(env)).filter((app) => pageOf(app) === url);

// The same for one person and project every time, and not to be guessed by anyone else.
const codeFor = async (env, userId, url) => `handset-${(await sha256(`${env.RATE_SALT ?? ""}:dev:${userId}:${url}`)).slice(0, 16)}`;

// Which project is meant is looked up here, so a claim can never cover somebody else's app.
async function claimedProject(env, input) {
  if (Number.isInteger(input.requestId)) {
    const row = await one(env, "SELECT name, url FROM submissions WHERE id = ? AND status != 'blocked'", input.requestId);
    if (row) return row;
  } else if (input.appId) {
    const id = storedId(text(input.appId, "App id", 100));
    const app = (await allApps(env)).find((entry) => storedId(entry.id) === id);
    const url = app && pageOf(app);
    if (url) return { name: app.name, url };
  }
  throw new ApiError(404, "That app isn't in the store");
}

export async function claimApp(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "claim", 20, DAY, user);
  const { name, url } = await claimedProject(env, await body(request));
  if (url.startsWith("https://f-droid.org/")) throw new ApiError(400, "This needs a GitHub, GitLab or Codeberg project");
  await run(env, "INSERT INTO dev_claims (user_id, url, name, created_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", user.id, url, name, Date.now());
  const claim = await one(env, "SELECT verified_at FROM dev_claims WHERE user_id = ? AND url = ?", user.id, url);
  return json({ name, url, code: await codeFor(env, user.id, url), verified: claim.verified_at > 0 }, 201);
}

const ownClaim = async (env, request, action) => {
  const user = await currentUser(env, request);
  await limit(env, request, action, 30, HOUR, user);
  const url = projectUrl((await body(request)).url);
  const claim = await one(env, "SELECT * FROM dev_claims WHERE user_id = ? AND url = ?", user.id, url);
  if (!claim) throw new ApiError(404, "Add the app first");
  return { user, url, claim };
};

/** Looks for the code in the project. Only someone who can change the project can put it there. */
export async function checkClaim(env, request) {
  const { user, url, claim } = await ownClaim(env, request, "claim-check");
  if (!claim.verified_at) {
    const code = await codeFor(env, user.id, url);
    const raw = rawFiles(url);
    const files = await Promise.all(
      ["handset.txt", "README.md", "readme.md"].map((file) =>
        fetch(raw + file, { headers: { "user-agent": "handset-store-worker" }, signal: AbortSignal.timeout(8000) })
          .then((response) => (response.ok ? response.text() : ""))
          .catch(() => ""),
      ),
    );
    if (!files.some((file) => file.includes(code))) {
      throw new ApiError(409, "The code isn't in the project yet. After saving it, give the site about 5 minutes.");
    }
    await run(env, "UPDATE dev_claims SET verified_at = ? WHERE user_id = ? AND url = ?", Date.now(), user.id, url);
  }
  return json({ verified: true });
}

export async function dropClaim(env, request) {
  const { user, url } = await ownClaim(env, request, "claim-drop");
  await run(env, "DELETE FROM dev_claims WHERE user_id = ? AND url = ?", user.id, url);
  return json({ ok: true });
}

/** Everything Handset knows about this account's own apps. What GitHub counts, the phone asks GitHub for. */
export async function devPanel(env, request) {
  const user = await currentUser(env, request);
  await limit(env, request, "dev", 120, HOUR, user);
  const claims = await query(env, "SELECT name, url, verified_at FROM dev_claims WHERE user_id = ? ORDER BY created_at DESC LIMIT 20", user.id);
  const votes = claims.length ? await voteTotals(env) : {};
  const projects = await Promise.all(
    claims.map(async ({ name, url, verified_at: verified }) => {
      if (!verified) return { name, url, verified: false, code: await codeFor(env, user.id, url) };
      const listed = await appsOf(env, url);
      const asked = await one(env, "SELECT status, icon FROM submissions WHERE url = ? ORDER BY id DESC LIMIT 1", url);
      const apps = await Promise.all(
        listed.slice(0, 10).map(async (app) => {
          const id = storedId(app.id);
          const [totals, reviews, problems, edit] = await Promise.all([
            one(env, `SELECT COUNT(*) AS n, COALESCE(SUM(stars), 0) AS sum FROM reviews WHERE app_id = ? AND ${SHOWN}`, id),
            query(env, `${REVIEW} WHERE app_id = ? AND ${SHOWN} ORDER BY reviews.id DESC LIMIT 50`, id),
            query(
              env,
              `SELECT message, app_version AS version, device_model AS phone, android_sdk AS sdk, created_at AS at FROM responses
               WHERE kind = 'broken' AND prompt_id IN (${everyId([id]).map(() => "?").join(", ")}) ORDER BY id DESC LIMIT 20`,
              ...everyId([id]),
            ),
            one(env, "SELECT details FROM app_edits WHERE app_id = ?", app.id),
          ]);
          return {
            id: app.id,
            name: app.name,
            icon: app.icon ?? "",
            votes: votes[app.id] ?? 0,
            reviewCount: totals.n,
            starSum: totals.sum,
            reviews: reviews.map(publicReview),
            problems,
            edited: !!edit,
            details: {
              name: app.name,
              description: app.description ?? app.summary ?? "",
              category: app.category ?? "",
              website: app.website ?? "",
              icon: app.icon ?? "",
              screenshots: app.screenshots ?? [],
              ...(edit && JSON.parse(edit.details)),
            },
          };
        }),
      );
      return { name, url, verified: true, status: listed.length ? "listed" : (asked?.status ?? ""), icon: listed[0]?.icon ?? asked?.icon ?? "", apps };
    }),
  );
  return json({ projects });
}

/** The listed app, when this account has confirmed that its project is theirs. */
async function ownApp(env, user, matches) {
  const app = (await allApps(env)).find(matches);
  return app && (await one(env, "SELECT url FROM dev_claims WHERE user_id = ? AND url = ? AND verified_at > 0", user.id, pageOf(app))) ? app : null;
}

const pageChanged = async (env) => {
  forget(env, "approved_apps");
  await purgeEdge("/catalog/approved");
  return json({ ok: true });
};

/** A developer's own words and pictures for their page. The project, package and downloads can't be changed here. */
export async function editApp(env, request, id) {
  const user = await currentUser(env, request);
  await limit(env, request, "dev-edit", 40, HOUR, user);
  const app = await ownApp(env, user, (entry) => entry.id === id);
  if (!app) throw new ApiError(403, "Only the app's developer can change its page");
  const input = await body(request);
  const icon = pictureUrl(input.icon);
  if (!icon) throw new ApiError(400, "Add an icon");
  const details = {
    name: text(input.name, "App name", 80),
    description: text(input.description, "Description", 2000, { min: 20 }),
    category: text(input.category, "Category", 40).toLowerCase(),
    website: webUrl(input.website, "Website", { required: false, httpsOnly: true }),
    icon,
    screenshots: cleanShots(input.screenshots),
    // Phones check it, so a fork that shares an app's name never changes the original's page.
    page: pageOf(app),
  };
  await run(
    env,
    `INSERT INTO app_edits (app_id, user_id, details, updated_at) VALUES (?, ?, ?, ?)
     ON CONFLICT (app_id) DO UPDATE SET user_id = excluded.user_id, details = excluded.details, updated_at = excluded.updated_at`,
    app.id,
    user.id,
    JSON.stringify(details),
    Date.now(),
  );
  return pageChanged(env);
}

/** Takes the page back to what the store found itself. */
export async function undoEdit(env, request, id) {
  const user = await currentUser(env, request);
  await limit(env, request, "dev-edit", 40, HOUR, user);
  if (!(await ownApp(env, user, (entry) => entry.id === id))) throw new ApiError(403, "Only the app's developer can change its page");
  await run(env, "DELETE FROM app_edits WHERE app_id = ?", id);
  return pageChanged(env);
}

export async function replyToReview(env, request, id) {
  const user = await currentUser(env, request);
  await limit(env, request, "reply", 60, HOUR, user);
  const words = text((await body(request)).body, "Reply", 500, { required: false });
  const review = await one(env, "SELECT app_id, voter FROM reviews WHERE id = ?", id);
  if (!review) throw new ApiError(404, "No such review");
  const app = await ownApp(env, user, (entry) => storedId(entry.id) === review.app_id);
  if (!app) throw new ApiError(403, "Only the app's developer can reply");
  await run(env, "UPDATE reviews SET reply = ?, replied_at = ? WHERE id = ?", words, words ? Date.now() : 0, id);
  if (words) await tell(env, review.voter, `The developer of ${app.name} replied`, words, `handset://app/${app.id}`);
  return json({ ok: true });
}

// ---- Accounts ----

/** What a phone did before its owner signed in now belongs to the account. */
export async function moveToAccount(env, device, userId) {
  const account = `user:${userId}`;
  await run(env, "INSERT INTO app_votes (user_id, app_id) SELECT ?, app_id FROM phone_votes WHERE voter = ? ON CONFLICT DO NOTHING", userId, device);
  await run(env, "DELETE FROM phone_votes WHERE voter = ?", device);
  // An app the account already reviewed keeps that review.
  await run(env, "UPDATE OR IGNORE reviews SET voter = ? WHERE voter = ?", account, device);
  await run(env, "DELETE FROM reviews WHERE voter = ?", device);
  await run(env, "UPDATE notices SET voter = ? WHERE voter = ?", account, device);
  forget(env, "votes");
}

export async function forgetAccount(env, userId) {
  const account = `user:${userId}`;
  await run(env, "DELETE FROM review_reports WHERE review_id IN (SELECT id FROM reviews WHERE voter = ?)", account);
  await run(env, "DELETE FROM reviews WHERE voter = ?", account);
  await run(env, "DELETE FROM notices WHERE voter = ?", account);
  for (const table of ["points", "badges", "board_members", "post_comments", "report_senders", "dev_claims", "app_edits"]) {
    await run(env, `DELETE FROM ${table} WHERE user_id = ?`, userId);
  }
}
