// Writes what phones look for into signed files in a public GitHub repository, so a phone
// that only wants to know "is there anything new?" never has to ask this server.
//
//   news.json       announcements, hidden apps, the newest posts, requests and accepted apps
//   approved.json   the accepted apps, as /catalog/approved lists them
//   community.json  the posts and requests, with their counts
//   reviews.json    stars, newest reviews, and votes per app, the weekly goal and list
//
// Needs the secrets NEWS_KEY (made by news-key.mjs) and NEWS_TOKEN (a GitHub token that can write to
// NEWS_REPO and nothing else), and the vars NEWS_REPO and SITE. Without them nothing is published.
import { forget } from "./cache.js";
import { noticeTags } from "./crowd.js";
import { everyId } from "./ids.js";
import { approvedApps, publicPrompts, setting } from "./owner.js";
import { sha256 } from "./shared.js";

export const NEWS_FILES = ["approved", "community", "reviews", "news"];
const STATE = "news_state";
const LOCK = "news_lock";
const LOCK_MS = 30_000;
// Whoever made the token would be the author anyway. Spelled out so that never depends on the token.
const AUTHOR = { name: "sunraku-dev7", email: "370988694+sunraku-dev7@users.noreply.github.com" };
const README = `# Handset news

Handset Store checks these files for new announcements, blog posts, app requests and newly added apps.

- \`news.json\` has the newest of each, and the ids of apps hidden from the store.
- \`approved.json\` lists the apps accepted from requests.
- \`community.json\` has the blog posts and open requests with their counts.
- \`reviews.json\` has the stars, newest reviews and votes of each app.

The store's server writes and signs them all. The app ignores any file with a wrong signature, so editing one by hand changes nothing on phones.

The app is at https://github.com/sunraku-dev7/handset-store
`;

/** The public name of one person's talk with the devs. Says nothing about who they are. */
export const chatTag = async (env, voter) => (await sha256(`${env.RATE_SALT ?? ""}:ping:${voter}`)).slice(0, 16);

// WebCrypto gives the two halves of a signature side by side. Android reads them as DER.
export function toDer(raw) {
  const part = (half) => {
    let start = 0;
    while (start < half.length - 1 && half[start] === 0) start++;
    const bytes = [...half.subarray(start)];
    if (bytes[0] & 0x80) bytes.unshift(0);
    return [0x02, bytes.length, ...bytes];
  };
  const body = [...part(raw.subarray(0, 32)), ...part(raw.subarray(32))];
  return new Uint8Array([0x30, body.length, ...body]);
}

async function sign(env, body) {
  const secret = Uint8Array.from(atob(env.NEWS_KEY.trim()), (char) => char.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", secret, { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const raw = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, new TextEncoder().encode(body));
  return JSON.stringify({ body, sig: btoa(String.fromCharCode(...toDer(new Uint8Array(raw)))) });
}

const row = async (env, key) => {
  const found = await env.DB.prepare("SELECT value FROM settings WHERE key = ?").bind(key).first();
  return found ? JSON.parse(found.value) : null;
};

async function contents(env, { posts, requests, crowd }) {
  // This copy of the server may not have seen what another one just saved.
  forget(env, "posts", "requests", "approved_apps", "votes", "setting:goal", "setting:prompts", "setting:controls", "setting:chat");
  const [blog, open, approved, prompts, controls, listed, chats, reviews, notes] = await Promise.all([
    posts(env),
    requests(env),
    approvedApps(env).then((response) => response.json()),
    publicPrompts(env, { url: env.SITE }).then((response) => response.json()),
    setting(env, "controls", { blockedAppIds: [], blockedPackages: [] }),
    env.DB.prepare(
      `SELECT id, name, url FROM submissions JOIN request_approvals ON submission_id = submissions.id
       WHERE status = 'approved' ORDER BY approved_at DESC, id DESC LIMIT 30`,
    ).all(),
    env.DB.prepare(
      "SELECT voter, MAX(created_at) AS at FROM dev_messages WHERE from_dev = 1 GROUP BY voter ORDER BY at DESC LIMIT 200",
    ).all(),
    crowd(env),
    noticeTags(env),
  ]);
  const tags = await Promise.all(chats.results.map(async (chat) => [await chatTag(env, chat.voter), chat.at]));
  const newest = (list) => [...list].sort((a, b) => b.id - a.id).slice(0, 10);
  return {
    approved,
    community: { posts: blog, requests: open.map(({ user_id, ...request }) => request) },
    reviews,
    news: {
      prompts: { ...prompts, chats: Object.fromEntries(tags), notes },
      controls: { ...controls, blockedAppIds: everyId(controls.blockedAppIds) },
      posts: newest(blog).map(({ id, title, author, authorName }) => ({ id, title, author, authorName })),
      requests: newest(open).map(({ id, name }) => ({ id, name })),
      listed: listed.results,
    },
  };
}

/** The files as they should read now, with the time each last changed. */
async function build(env, lists) {
  const [now, before] = [await contents(env, lists), (await row(env, STATE)) ?? {}];
  const files = {};
  for (const name of NEWS_FILES) {
    // The newest state of the others goes into news.json, which is why it comes last.
    const stamps = name === "news" ? { approved: files.approved.at, community: files.community.at, reviews: files.reviews.at } : undefined;
    const content = { ...now[name], stamps };
    const hash = await sha256(JSON.stringify(content));
    const same = before[name]?.hash === hash;
    const at = same ? before[name].at : Math.max(Date.now(), (before[name]?.at ?? 0) + 1);
    files[name] = { hash, at, same, body: JSON.stringify({ file: name, at, ...content }) };
  }
  return files;
}

export async function newsFile(env, name, lists) {
  return sign(env, (await build(env, lists))[name].body);
}

async function github(env, method, path, input) {
  const response = await fetch(`https://api.github.com/repos/${env.NEWS_REPO}/git/${path}`, {
    method,
    headers: {
      accept: "application/vnd.github+json",
      authorization: `Bearer ${env.NEWS_TOKEN}`,
      "content-type": "application/json",
      "user-agent": "handset-api",
    },
    body: JSON.stringify(input),
  });
  if (!response.ok) throw new Error(`GitHub ${path.split("/")[0]}: HTTP ${response.status}`);
  return response.json();
}

// One commit with no parent, so the repository never grows.
async function push(env, files) {
  const tree = [
    { path: ".nojekyll", mode: "100644", type: "blob", content: "" },
    { path: "README.md", mode: "100644", type: "blob", content: README },
  ];
  for (const name of NEWS_FILES) {
    tree.push({ path: `${name}.json`, mode: "100644", type: "blob", content: await sign(env, files[name].body) });
  }
  const { sha } = await github(env, "POST", "trees", { tree });
  const commit = await github(env, "POST", "commits", {
    message: "Update notices",
    tree: sha,
    parents: [],
    author: { ...AUTHOR, date: new Date().toISOString() },
    committer: { ...AUTHOR, date: new Date().toISOString() },
  });
  await github(env, "PATCH", "refs/heads/main", { sha: commit.sha, force: true });
}

// Two at once could leave the older one on top.
async function takeLock(env) {
  const now = Date.now();
  return env.DB.prepare(
    `INSERT INTO settings (key, value) VALUES (?, ?)
     ON CONFLICT (key) DO UPDATE SET value = excluded.value WHERE CAST(settings.value AS INTEGER) < ? RETURNING key`,
  )
    .bind(LOCK, String(now + LOCK_MS), now)
    .first();
}

/** Publishes what has changed. True when something was sent. */
export async function publishNews(env, lists) {
  if (!env.NEWS_KEY || !env.NEWS_TOKEN || !env.NEWS_REPO || !env.SITE) return false;
  for (let tries = 0; !(await takeLock(env)); tries++) {
    // The timer in wrangler.toml picks up whatever is left behind here.
    if (tries === 5) return false;
    await new Promise((done) => setTimeout(done, env.NEWS_WAIT_MS ?? 2000));
  }
  try {
    const files = await build(env, lists);
    if (NEWS_FILES.every((name) => files[name].same)) return false;
    await push(env, files);
    const state = Object.fromEntries(NEWS_FILES.map((name) => [name, { hash: files[name].hash, at: files[name].at }]));
    await env.DB.prepare("INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value")
      .bind(STATE, JSON.stringify(state))
      .run();
    return true;
  } finally {
    await env.DB.prepare("DELETE FROM settings WHERE key = ?").bind(LOCK).run();
  }
}
