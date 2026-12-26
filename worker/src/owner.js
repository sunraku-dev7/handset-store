// Everything the owner dashboard can do. The router checks the owner key before any of this runs.
import { ApiError, hex, json, projectUrl, text, username } from "./shared.js";

const APP_STATUS = { "request.approve": "approved", "request.reject": "rejected", "request.block": "blocked", "request.reopen": "pending" };
const POST_STATUS = { "post.approve": "approved", "post.reject": "rejected" };

const all = async (env, sql) => (await env.DB.prepare(sql).all()).results;
const run = (env, sql, ...values) => env.DB.prepare(sql).bind(...values).run();

export async function setting(env, key, fallback) {
  const row = await env.DB.prepare("SELECT value FROM settings WHERE key = ?").bind(key).first();
  return row ? JSON.parse(row.value) : fallback;
}

const save = (env, key, value) =>
  run(
    env,
    "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value",
    key,
    JSON.stringify(value),
  );

export async function ownerData(env) {
  const [requests, posts, users, messages, cards, pictures, controls, prompts, comments, tallies] = await Promise.all([
    all(
      env,
      `SELECT *,
         (SELECT COUNT(*) FROM request_votes WHERE submission_id = submissions.id) AS votes,
         (SELECT COUNT(*) FROM request_reports WHERE submission_id = submissions.id AND voter LIKE 'net:%') AS reports
       FROM submissions ORDER BY status != 'pending', votes DESC, id DESC LIMIT 500`,
    ),
    all(
      env,
      `SELECT blog_posts.id, title, body, status, blog_posts.created_at, users.username AS author,
         (SELECT COUNT(*) FROM post_likes WHERE post_id = blog_posts.id) AS likes
       FROM blog_posts JOIN users ON users.id = blog_posts.user_id
       ORDER BY status != 'pending', blog_posts.id DESC LIMIT 200`,
    ),
    all(
      env,
      `SELECT id, username, trusted, banned, created_at,
         (SELECT COUNT(*) FROM blog_posts WHERE user_id = users.id) AS posts
       FROM users ORDER BY id DESC LIMIT 500`,
    ),
    all(env, "SELECT * FROM responses WHERE kind != 'poll' ORDER BY id DESC LIMIT 300"),
    all(
      env,
      `SELECT share_cards.id, title, share_cards.created_at, users.username AS author
       FROM share_cards JOIN users ON users.id = share_cards.user_id ORDER BY share_cards.created_at DESC LIMIT 200`,
    ),
    all(
      env,
      `SELECT images.id, length(data) AS size, images.created_at, users.username AS author
       FROM images JOIN users ON users.id = images.user_id ORDER BY images.created_at DESC LIMIT 200`,
    ),
    setting(env, "controls", { blockedAppIds: [], blockedPackages: [] }),
    setting(env, "prompts", []),
    all(
      env,
      `SELECT request_comments.id, submission_id, body, users.username AS author
       FROM request_comments JOIN users ON users.id = request_comments.user_id ORDER BY request_comments.id DESC LIMIT 500`,
    ),
    all(env, "SELECT prompt_id, choice, COUNT(*) AS total FROM poll_votes GROUP BY prompt_id, choice"),
  ]);
  for (const request of requests) request.comments = comments.filter((comment) => comment.submission_id === request.id);
  return json({ requests, posts, users, messages, cards, pictures, controls, prompts, tallies });
}

// The details of an app, checked the same way whether it is new or being changed.
function appDetails(input) {
  const packageName = text(input.packageName, "Package name", 200, { required: false });
  if (packageName && !/^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/.test(packageName)) {
    throw new ApiError(400, "Package name is not valid");
  }
  return [
    text(input.name, "App name", 80),
    packageName,
    text(input.category, "Category", 40).toLowerCase(),
    text(input.description, "Description", 1000, { required: false }),
  ];
}

async function addApp(env, input) {
  const url = projectUrl(input.url);
  const [, host, owner] = url.match(/^https:\/\/([^/]+)\/([^/]+)/);
  const existing = await env.DB.prepare("SELECT id FROM submissions WHERE url = ?").bind(url).first();
  if (existing) throw new ApiError(409, "That project is already in the list");
  await run(
    env,
    `INSERT INTO submissions (user_id, name, package_name, category, description, url, note, icon, status, created_at)
     VALUES (0, ?, ?, ?, ?, ?, '', ?, 'approved', ?)`,
    ...appDetails(input),
    url,
    host === "github.com" ? `https://github.com/${owner}.png` : "",
    Date.now(),
  );
}

async function removeUser(env, id) {
  await run(env, "DELETE FROM post_likes WHERE voter = ? OR post_id IN (SELECT id FROM blog_posts WHERE user_id = ?)", `user:${id}`, id);
  for (const table of ["sessions", "blog_posts", "share_cards", "images", "app_votes", "request_comments"]) {
    await run(env, `DELETE FROM ${table} WHERE user_id = ?`, id);
  }
  await run(env, "DELETE FROM request_votes WHERE voter = ?", `user:${id}`);
  await run(env, "DELETE FROM request_owners WHERE voter = ?", `user:${id}`);
  await run(env, "DELETE FROM users WHERE id = ?", id);
}

// Apps to hide and announcements are small lists, saved whole.
const names = (value) =>
  (Array.isArray(value) ? value : []).slice(0, 500).map((item) => text(item, "Entry", 200));

function promptList(value) {
  if (!Array.isArray(value) || value.length > 20) throw new ApiError(400, "Too many announcements");
  return value.map((item) => {
    const type = ["announcement", "poll", "feedback"].includes(item?.type) ? item.type : "announcement";
    const options = names(item.options).slice(0, 6);
    if (type === "poll" && options.length < 2) throw new ApiError(400, "A poll needs two or more choices");
    const ctaUrl = text(item.ctaUrl, "Button link", 500, { required: false });
    if (ctaUrl && !ctaUrl.startsWith("https://")) throw new ApiError(400, "The button link must start with https://");
    const expiresAt = text(item.expiresAt, "Last day", 10, { required: false });
    if (expiresAt && !/^\d{4}-\d{2}-\d{2}$/.test(expiresAt)) throw new ApiError(400, "Write the last day as 2026-01-31");
    return {
      id: text(item.id, "Id", 60, { required: false }) || hex(crypto.getRandomValues(new Uint8Array(6))),
      type,
      title: text(item.title, "Title", 120),
      body: text(item.body, "Message", 1000, { required: false }),
      options,
      ctaLabel: text(item.ctaLabel, "Button words", 40, { required: false }),
      ctaUrl,
      expiresAt,
    };
  });
}

export async function ownerAction(env, input) {
  const { action } = input;
  const id = Number(input.id);
  if (APP_STATUS[action]) {
    await run(env, "UPDATE submissions SET status = ? WHERE id = ?", APP_STATUS[action], id);
    // The store lists newest first by the day of approval, not the day it was sent in.
    if (action === "request.approve") {
      await run(env, "INSERT OR IGNORE INTO request_approvals (submission_id, approved_at) VALUES (?, ?)", id, Date.now());
    } else {
      await run(env, "DELETE FROM request_approvals WHERE submission_id = ?", id);
    }
  } else if (action === "request.edit") {
    await run(env, "UPDATE submissions SET name = ?, package_name = ?, category = ?, description = ? WHERE id = ?", ...appDetails(input), id);
  } else if (action === "request.add") {
    await addApp(env, input);
  } else if (action === "request.delete") {
    for (const table of ["request_votes", "request_reports", "request_comments", "request_owners", "request_approvals"]) await run(env, `DELETE FROM ${table} WHERE submission_id = ?`, id);
    await run(env, "DELETE FROM submissions WHERE id = ?", id);
  } else if (action === "comment.delete") {
    await run(env, "DELETE FROM request_comments WHERE id = ?", id);
  } else if (action === "request.clearReports") {
    await run(env, "DELETE FROM request_reports WHERE submission_id = ?", id);
  } else if (POST_STATUS[action]) {
    await run(env, "UPDATE blog_posts SET status = ? WHERE id = ?", POST_STATUS[action], id);
  } else if (action === "post.delete") {
    await run(env, "DELETE FROM post_likes WHERE post_id = ?", id);
    await run(env, "DELETE FROM blog_posts WHERE id = ?", id);
  } else if (action === "user.trust" || action === "user.untrust") {
    await run(env, "UPDATE users SET trusted = ? WHERE username = ?", action === "user.trust" ? 1 : 0, username(input.username));
  } else if (action === "user.ban") {
    await run(env, "UPDATE users SET banned = 1, trusted = 0 WHERE id = ?", id);
    await run(env, "DELETE FROM sessions WHERE user_id = ?", id);
    await run(env, "UPDATE blog_posts SET status = 'rejected' WHERE user_id = ?", id);
    await run(env, "DELETE FROM request_comments WHERE user_id = ?", id);
  } else if (action === "user.unban") {
    await run(env, "UPDATE users SET banned = 0 WHERE id = ?", id);
  } else if (action === "user.delete") {
    await removeUser(env, id);
  } else if (action === "message.delete") {
    await run(env, "DELETE FROM responses WHERE id = ?", id);
  } else if (action === "broken.clear") {
    await run(env, "DELETE FROM responses WHERE kind = 'broken' AND prompt_id = ?", String(input.id));
  } else if (action === "card.delete") {
    await run(env, "DELETE FROM share_cards WHERE id = ?", String(input.id));
  } else if (action === "picture.delete") {
    await run(env, "DELETE FROM images WHERE id = ?", String(input.id));
  } else if (action === "controls.save") {
    await save(env, "controls", { blockedAppIds: names(input.blockedAppIds), blockedPackages: names(input.blockedPackages) });
  } else if (action === "prompts.save") {
    // Each keeps the day it was first published.
    const before = new Map((await setting(env, "prompts", [])).map((prompt) => [prompt.id, prompt.createdAt]));
    const today = new Date().toISOString().slice(0, 10);
    const list = promptList(input.prompts).map((prompt) => ({
      ...prompt,
      createdAt: before.has(prompt.id) ? (before.get(prompt.id) ?? "") : today,
    }));
    await save(env, "prompts", list);
  } else {
    throw new ApiError(400, "Unknown action");
  }
  return json({ ok: true });
}

// Accepted apps in the shape catalog-pipeline/sources.json uses. The catalog build reads this.
export async function approvedApps(env) {
  const rows = await all(env, `SELECT submissions.*, approved_at FROM submissions
    LEFT JOIN request_approvals ON submission_id = submissions.id WHERE status = 'approved' ORDER BY id`);
  const apps = rows.map((row) => {
    const link = new URL(row.url);
    const parts = link.pathname.split("/").filter(Boolean);
    const kind = { "github.com": "github", "gitlab.com": "gitlab", "codeberg.org": "codeberg", "f-droid.org": "fdroid" }[
      link.hostname
    ];
    return {
      id: row.name.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || `app-${row.id}`,
      name: row.name,
      package: row.package_name,
      category: row.category.toLowerCase(),
      author: kind === "fdroid" ? "" : parts[0],
      icon: row.icon,
      summary: row.description.slice(0, 200),
      license: "FOSS",
      trust: "VERIFIED_SOURCE",
      screenshots: JSON.parse(row.screenshots),
      source:
        kind === "fdroid" ? { kind, package: parts.at(-1) } : { kind, repo: parts.join("/"), asset_keyword: "" },
      added_at: new Date(row.approved_at ?? row.created_at).toISOString().slice(0, 10),
    };
  });
  return json({ apps });
}

const CATALOG = "https://cdn.jsdelivr.net/gh/sunraku-dev7/handset-data@data/apps.json";

// The apps phones can see, so one can be picked and hidden.
export async function storeApps(env) {
  const response = await fetch(env.CATALOG_URL ?? CATALOG).catch(() => null);
  if (!response?.ok) throw new ApiError(502, "Couldn't read the store list. Try again.");
  const accepted = (await (await approvedApps(env)).json()).apps;
  const seen = new Set();
  const apps = [...accepted, ...(await response.json())]
    .filter((app) => app.id && !seen.has(app.id) && seen.add(app.id))
    .map((app) => ({
      id: app.id,
      name: app.name,
      package: app.package ?? app.packageName ?? "",
      icon: app.icon ?? "",
      author: app.author ?? "",
      category: app.category ?? "",
    }));
  return json({ apps });
}

export async function publicPrompts(env, request) {
  const origin = new URL(request.url).origin;
  const paths = { poll: "/poll", feedback: "/feedback" };
  const prompts = (await setting(env, "prompts", [])).map((prompt) =>
    paths[prompt.type] ? { ...prompt, endpointUrl: origin + paths[prompt.type] } : prompt,
  );
  return json({ prompts });
}

