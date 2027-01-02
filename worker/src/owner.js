// Everything the owner dashboard can do. The router checks the owner key before any of this runs.
import { forget, purgeEdge, remember } from "./cache.js";
import { blogDecided, DEFAULT_GOAL, forgetAccount, removeReview, reportsWereRight, requestDecided, take } from "./crowd.js";
import { keepIcon } from "./pictures.js";
import { forPhones, promptList } from "./prompts.js";
import { PLANS, readNewApps, readProject, saveFacts, SYSTEMS } from "./reads.js";
import { ApiError, appId, cleanShots, hex, json, pictureUrl, projectUrl, text, username } from "./shared.js";

const APP_STATUS = { "request.approve": "approved", "request.reject": "rejected", "request.block": "blocked", "request.reopen": "pending" };
const POST_STATUS = { "post.approve": "approved", "post.reject": "rejected" };

const all = async (env, sql) => (await env.DB.prepare(sql).all()).results;
const run = (env, sql, ...values) => env.DB.prepare(sql).bind(...values).run();

export async function setting(env, key, fallback) {
  return remember(
    env,
    `setting:${key}`,
    key === "prompts" || key === "chat" ? 60_000 : 300_000,
    async () => {
      const row = await env.DB.prepare("SELECT value FROM settings WHERE key = ?").bind(key).first();
      return row ? JSON.parse(row.value) : fallback;
    },
    { staleFallback: true },
  );
}

const save = async (env, key, value) => {
  await run(
    env,
    "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value",
    key,
    JSON.stringify(value),
  );
  forget(env, `setting:${key}`);
  await purgeEdge(`/${key}.json`);
};

/** What people and the owner wrote to each other since message [after], oldest first. */
export async function chatsAfter(env, after = 0) {
  const { results } = await env.DB.prepare(
    `SELECT dev_messages.id, voter, from_dev, body, about, phone, seen, dev_messages.created_at, users.username
     FROM dev_messages LEFT JOIN users ON users.id = CASE WHEN voter LIKE 'user:%' THEN CAST(substr(voter, 6) AS INTEGER) END
     WHERE dev_messages.id > ? ORDER BY dev_messages.id DESC LIMIT 500`,
  )
    .bind(after)
    .all();
  return results.reverse();
}

export async function ownerData(env) {
  const [requests, posts, users, messages, cards, pictures, controls, prompts, comments, tallies, chats, reviews, goal, claims, edits] = await Promise.all([
    all(
      env,
      `SELECT submissions.*, tv, pc, plan, fixed,
         (SELECT COUNT(*) FROM request_votes WHERE submission_id = submissions.id) AS votes,
         (SELECT COUNT(*) FROM request_reports WHERE submission_id = submissions.id AND voter LIKE 'net:%') AS reports
       FROM submissions LEFT JOIN app_facts ON app_facts.url = submissions.url
       ORDER BY status != 'pending', votes DESC, id DESC LIMIT 500`,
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
    all(env, "SELECT * FROM responses WHERE kind != 'poll' ORDER BY created_at DESC, id DESC LIMIT 300"),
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
    chatsAfter(env),
    all(
      env,
      `SELECT reviews.id, app_id, stars, body, version, status, reply, reviews.created_at, users.username AS author,
         (SELECT COUNT(*) FROM review_reports WHERE review_id = reviews.id AND voter LIKE 'net:%') AS reports
       FROM reviews LEFT JOIN users ON users.id = CASE WHEN voter LIKE 'user:%' THEN CAST(substr(voter, 6) AS INTEGER) END
       ORDER BY reviews.id DESC LIMIT 300`,
    ),
    setting(env, "goal", DEFAULT_GOAL),
    all(
      env,
      `SELECT dev_claims.name, url, verified_at, users.username AS author FROM dev_claims JOIN users ON users.id = user_id
       ORDER BY dev_claims.created_at DESC LIMIT 200`,
    ),
    all(
      env,
      `SELECT app_id, details, updated_at, users.username AS author FROM app_edits LEFT JOIN users ON users.id = user_id
       ORDER BY updated_at DESC LIMIT 200`,
    ),
  ]);
  for (const request of requests) request.comments = comments.filter((comment) => comment.submission_id === request.id);
  return json({ requests, posts, users, messages, cards, pictures, controls, prompts, tallies, chats, reviews, goal, claims, edits, plans: PLANS });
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
  const parts = new URL(url).pathname.split("/").filter(Boolean);
  const existing = await env.DB.prepare("SELECT id FROM submissions WHERE url = ?").bind(url).first();
  if (existing) throw new ApiError(409, "That project is already in the list");
  const [name, givenPackage, category, description] = appDetails(input);
  const packageName = givenPackage || (host === "f-droid.org" ? parts.at(-1) : "");
  const icon = (await keepIcon(env, input.icon)) || (host === "github.com" ? `https://github.com/${owner}.png` : "");
  const screenshots = JSON.stringify(cleanShots(input.screenshots));
  await run(
    env,
    `INSERT INTO submissions (user_id, name, package_name, category, description, url, note, icon, screenshots, status, created_at)
     VALUES (0, ?, ?, ?, ?, ?, '', ?, ?, 'approved', ?)`,
    name,
    packageName,
    category,
    description,
    url,
    icon,
    screenshots,
    Date.now(),
  );
}

const textFetch = async (url, headers = {}) => {
  const init = { headers: { "user-agent": "handset-store-worker", ...headers }, signal: AbortSignal.timeout(8000) };
  const res = await fetch(url, init).catch(() => null);
  return res?.ok ? res.text() : "";
};
const jsonFetch = async (url) => {
  const raw = await textFetch(url);
  try {
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
};
const ogMeta = (html, name) =>
  (html.match(new RegExp(`<meta[^>]+property=["']og:${name}["'][^>]+content=["']([^"']*)["']`, "i"))?.[1] ?? "")
    .replace(/&quot;/g, "\"")
    .replace(/&#39;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&amp;/g, "&");

function readmeShotsFromText(md, base) {
  const found = [];
  let under = false;
  for (const line of md.split(/\r?\n/)) {
    if (/^\s*(#{1,4}\s|<h[1-4]\b)/i.test(line)) under = /screen|preview|gallery|showcase|demo/i.test(line);
    const matches = [
      ...[...line.matchAll(/!\[([^\]]*)\]\(\s*<?([^)\s>]+)/g)].map((m) => [m[1], m[2]]),
      ...[...line.matchAll(/<img\b[^>]+>/gi)].map((m) => [
        m[0].match(/\balt\s*=\s*["']([^"']*)["']/i)?.[1] ?? "",
        m[0].match(/\bsrc\s*=\s*["']([^"']+)["']/i)?.[1] ?? "",
      ]),
    ];
    for (const [alt, rawUrl] of matches) {
      if (!rawUrl) continue;
      let resolved;
      try {
        resolved = new URL(rawUrl.replace(/&amp;/g, "&").replace(/ /g, "%20"), base).href;
      } catch {
        continue;
      }
      resolved = resolved.replace(/github\.com\/([^/]+\/[^/]+)\/blob\//, "raw.githubusercontent.com/$1/");
      if (!resolved.startsWith("https://")) continue;
      if (/shields\.io|badge|trendshift|capsule-render|readme-typing-svg|skillicons\.dev|count\.getloli|ko-fi|paypal|buymeacoffee|contributors|\.svg(\?|$)|logo|banner|get-?it|ic_launcher/i.test(resolved)) continue;
      if (under || /screenshot|screen_|\/screens?\/|preview|phonescreenshots|user-attachments\/assets\/|user-images\.githubusercontent\.com\//i.test(resolved) || /screenshot|screen|preview/i.test(alt)) {
        const safe = pictureUrl(resolved);
        if (safe && !found.includes(safe)) found.push(safe);
        if (found.length >= 6) return found;
      }
    }
  }
  return found;
}

// apps-zh.webp is left out when apps-en.webp is there too.
const OTHER_LANGUAGE = /([-_])(ar|de|es|fa|fr|hi|id|it|ja|ko|nl|pl|pt|ru|tr|uk|vi|zh)([-_][a-z]{2,4})?(?=\.[a-z]+$)/;

// Bundled libraries and their samples bring icons of their own.
const NOT_THE_APP =
  /(^|\/)(samples?|demos?|examples?|third[-_]?party|external|vendor|node_modules|jni|libs?|submodules|debug|test|androidTest|wear|tv)\//i;

// Listings in other languages, round launcher icons, and the large copy some tools export.
const LAST_ICON_RULES = [
  /(^|\/)metadata\/(android\/)?[^/]+\/(images\/)?icon\.(png|webp|jpg)$/i,
  /(^|\/)ic_launcher(-web|[-_]round)?\.(png|webp)$/i,
];
const LOGO_WORD = /(^|[^a-z])(icon|logo|ic_launcher|launcher)([^a-z]|$)/i;
const NOT_A_LOGO = /shields\.io|badge|get-?it|skillicons|ko-fi|paypal|buymeacoffee|f-?droid|play-?store|google-?play|obtainium/i;

/** The first picture in a readme named as a logo, by its file or by the words that describe it. */
export function readmeIcon(markdown, base) {
  const pictures = [
    ...[...markdown.matchAll(/!\[([^\]]*)\]\(\s*<?([^)\s>]+)/g)].map((m) => [m.index, m[1], m[2]]),
    ...[...markdown.matchAll(/<img\b[^>]+>/gi)].map((m) => [
      m.index,
      m[0].match(/\balt\s*=\s*["']([^"']*)["']/i)?.[1] ?? "",
      m[0].match(/\bsrc\s*=\s*["']([^"']+)["']/i)?.[1] ?? "",
    ]),
  ].sort((a, b) => a[0] - b[0]);
  for (const [, words, link] of pictures) {
    if (!link || NOT_A_LOGO.test(link) || NOT_A_LOGO.test(words)) continue;
    const file = link.split(/[?#]/)[0].split("/").pop();
    if (!LOGO_WORD.test(file.replace(/[_\d]+/g, " ")) && !LOGO_WORD.test(words)) continue;
    let found;
    try {
      found = new URL(link.replace(/&amp;/g, "&"), base).href;
    } catch {
      continue;
    }
    found = pictureUrl(found.replace(/github\.com\/([^/]+\/[^/]+)\/blob\//, "raw.githubusercontent.com/$1/"));
    if (found) return found;
  }
  return "";
}

// What the app's page in another store shows as its icon.
async function storeIcon(pkg) {
  if (!pkg) return "";
  const shelf = pictureUrl(ogMeta(await textFetch(`https://f-droid.org/en/packages/${pkg}/`), "image"));
  if (shelf && !shelf.includes("/assets/")) return shelf;
  const play = await textFetch(`https://play.google.com/store/apps/details?hl=en&id=${encodeURIComponent(pkg)}`, { "user-agent": "Mozilla/5.0" });
  return pictureUrl(ogMeta(play, "image"));
}

// The app's own icon from its files. Some keep only a vector launcher icon and a logo. LinkPreview.kt has the same list.
function iconFromPaths(paths, base, project) {
  const name = project.replace(/[^a-z0-9_-]/gi, ".");
  const rules = [
    /(^|\/)metadata\/(android\/)?en-US\/images\/icon\.(png|webp|jpg)$/i,
    /(^|\/)listings\/en-US\/(graphics\/)?icon\/[^/]+\.(png|webp|jpg)$/i,
    /(^|\/)ic_launcher-playstore\.png$/i,
    /(^|\/)res\/(mipmap|drawable)-xxxhdpi[^/]*\/(ic_launcher|app_?icon|launcher_icon)\.(png|webp)$/i,
    /(^|\/)res\/(mipmap|drawable)-xxhdpi[^/]*\/(ic_launcher|app_?icon|launcher_icon)\.(png|webp)$/i,
    /(^|\/)res\/(mipmap|drawable)-xhdpi[^/]*\/(ic_launcher|app_?icon|launcher_icon)\.(png|webp)$/i,
    new RegExp(`(^|/)${name}[-_](logo|icon)\\.(svg|png|webp)$`, "i"),
    /^([^/]+\/){0,3}(app[-_]?)?icon\.(png|webp|svg)$/i,
    /^([^/]+\/){0,3}(app[-_]?)?logo\.(png|webp|svg)$/i,
    /(^|\/)res\/(mipmap|drawable)[^/]*\/ic_launcher[^/]*(artwork|foreground)[^/]*\.(png|webp)$/i,
  ];
  const own = paths.filter((p) => !NOT_THE_APP.test(p));
  for (const rule of [...rules, ...LAST_ICON_RULES]) {
    const hit = own.filter((p) => rule.test(p)).sort((a, b) => Number(b.includes("src/main/")) - Number(a.includes("src/main/")) || a.length - b.length)[0];
    if (hit) return pictureUrl(base + hit.replace(/ /g, "%20"));
  }
  return "";
}

// A project owner's face or logo, which stands in only until the app's own icon is found.
const isAvatar = (url) => !url || /^https:\/\/(github\.com\/[^/]+\.png|avatars\.githubusercontent\.com\/)/i.test(url);

function treeShotsFromPaths(paths, base) {
  const present = new Set(paths.map((p) => p.toLowerCase()));
  const translated = (p) => OTHER_LANGUAGE.test(p) && present.has(p.replace(OTHER_LANGUAGE, "$1en"));
  const skip = /(^|\/)(src\/(androidTest|test)|node_modules|third_party|vendor)\/|golden|snapshot/i;
  const img = "\\.(png|jpe?g|webp)$";
  const rules = [
    new RegExp(`(^|/)metadata/(android/)?[^/]+/(images/)?phoneScreenshots/[^/]+${img}`, "i"),
    new RegExp(`(^|/)listings/[^/]+/(graphics/)?phone-screenshots/[^/]+${img}`, "i"),
    new RegExp(`(^|/)(screenshots?|screens|docs/img|docs/images)/([^/]+/)?[^/]+${img}`, "i"),
    new RegExp(`(^|/)screenshot[^/]*${img}`, "i"),
  ];
  const clean = paths.filter((p) => !skip.test(p) && !translated(p.toLowerCase()));
  for (const rule of rules) {
    const hits = clean.filter((p) => rule.test(p));
    if (!hits.length) continue;
    const picked = hits.find((p) => p.toLowerCase().includes("/en-us/")) ?? hits[0];
    const dir = picked.includes("/") ? picked.slice(0, picked.lastIndexOf("/") + 1) : "";
    return hits
      .filter((p) => (dir ? p.startsWith(dir) && !p.slice(dir.length).includes("/") : !p.includes("/")))
      .sort()
      .slice(0, 6)
      .map((p) => pictureUrl(base + p.replace(/ /g, "%20")))
      .filter(Boolean);
  }
  return [];
}

async function storeFallbackShots(pkg) {
  if (!pkg) return [];
  const fHtml = await textFetch(`https://f-droid.org/en/packages/${pkg}/`);
  if (fHtml) {
    const fShots = [...fHtml.matchAll(/(?:href|src)\s*=\s*["']([^"']+\/(?:phone|sevenInch)Screenshots\/[^"']+)["']/gi)]
      .map((m) => pictureUrl(m[1].replace(/&amp;/g, "&")));
    if (fShots.filter(Boolean).length) return cleanShots(fShots);
  }
  const pHtml = await textFetch(`https://play.google.com/store/apps/details?hl=en&id=${encodeURIComponent(pkg)}`, {
    "user-agent": "Mozilla/5.0",
  });
  if (pHtml) {
    const pShots = [...pHtml.matchAll(/<img\b[^>]+>/gi)]
      .filter((m) => /\balt\s*=\s*["']Screenshot(?:\s+image|\s+\d)/i.test(m[0]))
      .map((m) => m[0].match(/\bsrc\s*=\s*["'](https:\/\/play-lh\.googleusercontent\.com\/[^"'=]+)/i)?.[1])
      .filter(Boolean)
      .map((u) => `${u}=w720`);
    if (pShots.length) return cleanShots(pShots);
  }
  return [];
}

async function previewApp(input) {
  const url = projectUrl(input.url);
  const parsed = new URL(url);
  const host = parsed.hostname;
  const parts = parsed.pathname.split("/").filter(Boolean);
  let name = "";
  let packageName = text(input.packageName, "Package name", 200, { required: false });
  let description = "";
  let icon = "";
  let screenshots = [];
  let readmeLogo = "";

  if (host === "f-droid.org") {
    packageName = packageName || parts.at(-1);
    const base = `https://f-droid.org/en/packages/${packageName}/`;
    const html = await textFetch(base);
    name = ogMeta(html, "title").split(" | F-Droid")[0].trim();
    description = ogMeta(html, "description");
    icon = pictureUrl(ogMeta(html, "image"));
    screenshots = await storeFallbackShots(packageName);
  } else if (host === "github.com") {
    const path = parts.slice(0, 2).join("/");
    const base = `https://raw.githubusercontent.com/${path}/HEAD/`;
    const [repo, tree, listed, readme] = await Promise.all([
      jsonFetch(`https://api.github.com/repos/${path}`),
      jsonFetch(`https://api.github.com/repos/${path}/git/trees/HEAD?recursive=1`),
      jsonFetch(`https://api.github.com/repos/${path}/contents/fastlane/metadata/android/en-US/images/phoneScreenshots`),
      textFetch(`${base}README.md`),
    ]);
    readmeLogo = readmeIcon(readme, base);
    name = repo?.name ?? parts[1];
    description = repo?.description ?? "";
    const treePaths = (tree?.tree ?? []).map((item) => item.path).filter(Boolean);
    const fastlane = Array.isArray(listed) ? listed.map((f) => pictureUrl(f.download_url)).filter(Boolean).slice(0, 6) : [];
    icon =
      iconFromPaths(treePaths, base, parts[1]) ||
      pictureUrl(repo?.owner?.avatar_url ?? `https://github.com/${parts[0]}.png`);
    if (!packageName) {
      const gradle = ["app/build.gradle.kts", "app/build.gradle", "android/app/build.gradle.kts", "android/app/build.gradle"]
        .find((g) => treePaths.some((p) => p.toLowerCase() === g));
      if (gradle) {
        const gText = await textFetch(`${base}${gradle}`);
        const pkg = (gText.match(/\bapplicationId\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)["']/) ??
          gText.match(/\bnamespace\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)["']/))?.[1];
        if (pkg && !pkg.includes("$")) packageName = pkg;
      }
    }
    screenshots = fastlane.length ? fastlane : treeShotsFromPaths(treePaths, base);
    if (!screenshots.length && readme) screenshots = readmeShotsFromText(readme, base);
  } else if (host === "gitlab.com") {
    const path = parts.join("/");
    const encoded = encodeURIComponent(path);
    const [proj, tree] = await Promise.all([
      jsonFetch(`https://gitlab.com/api/v4/projects/${encoded}`),
      jsonFetch(`https://gitlab.com/api/v4/projects/${encoded}/repository/tree?recursive=true&per_page=100`),
    ]);
    const branch = proj?.default_branch || "main";
    const base = `https://gitlab.com/${path}/-/raw/${branch}/`;
    name = proj?.name ?? parts.at(-1);
    description = proj?.description ?? "";
    const avatar = proj?.avatar_url || proj?.namespace?.avatar_url || "";
    icon = pictureUrl(avatar.startsWith("/") ? `https://gitlab.com${avatar}` : avatar);
    const treePaths = Array.isArray(tree) ? tree.map((item) => item.path).filter(Boolean) : [];
    icon = iconFromPaths(treePaths, base, parts.at(-1)) || icon;
    screenshots = treeShotsFromPaths(treePaths, base);
    if (!screenshots.length && proj?.readme_url) {
      const readmeUrl = String(proj.readme_url).replace("/-/blob/", "/-/raw/");
      const readme = await textFetch(readmeUrl);
      if (readme) screenshots = readmeShotsFromText(readme, readmeUrl);
    }
  } else if (host === "codeberg.org") {
    const path = parts.slice(0, 2).join("/");
    const repo = await jsonFetch(`https://codeberg.org/api/v1/repos/${path}`);
    const branch = repo?.default_branch || "main";
    const base = `https://codeberg.org/${path}/raw/branch/${branch}/`;
    const [tree, readme] = await Promise.all([
      jsonFetch(`https://codeberg.org/api/v1/repos/${path}/git/trees/${branch}?recursive=true&per_page=1000`),
      textFetch(`${base}README.md`),
    ]);
    readmeLogo = readmeIcon(readme, base);
    name = repo?.name ?? parts[1];
    description = repo?.description ?? "";
    icon = pictureUrl(repo?.owner?.avatar_url ?? "");
    const treePaths = (tree?.tree ?? []).map((item) => item.path).filter(Boolean);
    icon = iconFromPaths(treePaths, base, parts[1]) || icon;
    screenshots = treeShotsFromPaths(treePaths, base);
    if (!screenshots.length && readme) screenshots = readmeShotsFromText(readme, base);
  }
  if (!screenshots.length && packageName) screenshots = await storeFallbackShots(packageName);
  if (isAvatar(icon) || !icon) icon = readmeLogo || (await storeIcon(packageName)) || icon;
  return { name, packageName, description, icon, screenshots };
}

// Older app versions send no pictures, or the owner's face as the icon, so look once when an app is accepted.
async function fillPictures(env, id) {
  const row = await env.DB.prepare("SELECT url, package_name, icon, screenshots FROM submissions WHERE id = ?").bind(id).first();
  if (!row || (row.screenshots !== "[]" && !isAvatar(row.icon))) return;
  const found = await previewApp({ url: row.url, packageName: row.package_name }).catch(() => null);
  const shots = cleanShots(found?.screenshots);
  if (row.screenshots === "[]" && shots.length) {
    await run(env, "UPDATE submissions SET screenshots = ? WHERE id = ?", JSON.stringify(shots), id);
  }
  if (isAvatar(row.icon) && found?.icon && !isAvatar(found.icon)) {
    await run(env, "UPDATE submissions SET icon = ? WHERE id = ?", found.icon, id);
  }
}

/** Looks at a project again, or for the first time. */
async function readApp(env, id) {
  const app = await env.DB.prepare("SELECT url, name, description, icon FROM submissions WHERE id = ?").bind(id).first();
  if (app) await saveFacts(env, app.url, await readProject(env, app), false);
}

/** What the owner set by hand. Left as found, it can still be read again. */
async function setFacts(env, id, input) {
  const plan = text(input.plan, "Paid plan", 40, { required: false });
  if (plan && !PLANS.some(({ key }) => key === plan)) throw new ApiError(400, "Pick a plan from the list");
  const facts = { tv: !!input.tv, pc: SYSTEMS.filter((system) => input.pc?.includes(system)), plan };
  const { url, ...old } = await env.DB.prepare(
    "SELECT submissions.url, tv, pc, plan, fixed FROM submissions LEFT JOIN app_facts ON app_facts.url = submissions.url WHERE submissions.id = ?",
  )
    .bind(id)
    .first();
  const same = !!old.tv === facts.tv && (old.pc ?? "[]") === JSON.stringify(facts.pc) && (old.plan ?? "") === plan;
  if (!same) await saveFacts(env, url, facts, true);
}

async function removeUser(env, id) {
  await run(env, "DELETE FROM post_likes WHERE voter = ? OR post_id IN (SELECT id FROM blog_posts WHERE user_id = ?)", `user:${id}`, id);
  await run(env, "DELETE FROM post_comments WHERE post_id IN (SELECT id FROM blog_posts WHERE user_id = ?)", id);
  await forgetAccount(env, id);
  for (const table of ["sessions", "blog_posts", "share_cards", "images", "app_votes", "request_comments"]) {
    await run(env, `DELETE FROM ${table} WHERE user_id = ?`, id);
  }
  await run(env, "DELETE FROM request_votes WHERE voter = ?", `user:${id}`);
  await run(env, "DELETE FROM request_owners WHERE voter = ?", `user:${id}`);
  await run(env, "DELETE FROM dev_messages WHERE voter = ?", `user:${id}`);
  await run(env, "DELETE FROM users WHERE id = ?", id);
}

// Writes to someone who wrote before, or to any account by its name.
async function sendChat(env, input) {
  const words = text(input.body, "Message", 2000);
  let to = String(input.to ?? "");
  if (input.username) {
    const user = await env.DB.prepare("SELECT id FROM users WHERE username = ?").bind(username(input.username)).first();
    if (!user) throw new ApiError(404, "No account has that name");
    to = `user:${user.id}`;
  } else if (!(await env.DB.prepare("SELECT id FROM dev_messages WHERE voter = ? LIMIT 1").bind(to).first())) {
    throw new ApiError(404, "That chat is gone");
  }
  await run(env, "INSERT INTO dev_messages (voter, from_dev, body, seen, created_at) VALUES (?, 1, ?, 1, ?)", to, words, Date.now());
  // Open phones watch this one time, and only look for messages once it moves.
  await save(env, "chat", Date.now());
  await purgeEdge("/prompts.json");
}

// Apps to hide and announcements are small lists, saved whole.
const names = (value) =>
  (Array.isArray(value) ? value : []).slice(0, 500).map((item) => text(item, "Entry", 200));

export async function ownerAction(env, input) {
  const { action } = input;
  const id = Number(input.id);
  if (APP_STATUS[action]) {
    await run(env, "UPDATE submissions SET status = ? WHERE id = ?", APP_STATUS[action], id);
    // The store lists newest first by the day of approval, not the day it was sent in.
    if (action === "request.approve") {
      await run(env, "INSERT OR IGNORE INTO request_approvals (submission_id, approved_at) VALUES (?, ?)", id, Date.now());
      await fillPictures(env, id);
      const known = await env.DB.prepare("SELECT 1 FROM app_facts JOIN submissions USING (url) WHERE submissions.id = ?").bind(id).first();
      // The timer looks again when this fails.
      if (!known) await readApp(env, id).catch((error) => console.error("Not read:", error.message));
    } else {
      await run(env, "DELETE FROM request_approvals WHERE submission_id = ?", id);
    }
    await requestDecided(env, id, APP_STATUS[action]);
  } else if (action === "request.edit") {
    // First, so a link that does not work changes nothing.
    const icon = input.icon === undefined ? null : await keepIcon(env, input.icon);
    await run(env, "UPDATE submissions SET name = ?, package_name = ?, category = ?, description = ? WHERE id = ?", ...appDetails(input), id);
    if (icon !== null) await run(env, "UPDATE submissions SET icon = ? WHERE id = ?", icon, id);
    if (input.screenshots !== undefined) {
      await run(env, "UPDATE submissions SET screenshots = ? WHERE id = ?", JSON.stringify(cleanShots(input.screenshots)), id);
    }
    if (input.plan !== undefined) await setFacts(env, id, input);
  } else if (action === "request.read") {
    await readApp(env, id);
  } else if (action === "edit.delete") {
    await run(env, "DELETE FROM app_edits WHERE app_id = ?", String(input.id));
  } else if (action === "request.preview") {
    return json({ ok: true, preview: await previewApp(input) });
  } else if (action === "request.add") {
    await addApp(env, input);
    await readNewApps(env, 1);
  } else if (action === "request.delete") {
    for (const table of ["request_votes", "request_reports", "request_comments", "request_owners", "request_approvals"]) await run(env, `DELETE FROM ${table} WHERE submission_id = ?`, id);
    await run(env, "DELETE FROM submissions WHERE id = ?", id);
    await take(env, "app", id);
  } else if (action === "comment.delete") {
    await run(env, "DELETE FROM request_comments WHERE id = ?", id);
  } else if (action === "request.clearReports") {
    await run(env, "DELETE FROM request_reports WHERE submission_id = ?", id);
  } else if (POST_STATUS[action]) {
    await run(env, "UPDATE blog_posts SET status = ? WHERE id = ?", POST_STATUS[action], id);
    await blogDecided(env, id, POST_STATUS[action]);
  } else if (action === "post.delete") {
    await run(env, "DELETE FROM post_likes WHERE post_id = ?", id);
    await run(env, "DELETE FROM post_comments WHERE post_id = ?", id);
    await run(env, "DELETE FROM blog_posts WHERE id = ?", id);
    await take(env, "blog", id);
  } else if (action === "user.trust" || action === "user.untrust") {
    await run(env, "UPDATE users SET trusted = ? WHERE username = ?", action === "user.trust" ? 1 : 0, username(input.username));
  } else if (action === "user.ban") {
    await run(env, "UPDATE users SET banned = 1, trusted = 0 WHERE id = ?", id);
    await run(env, "DELETE FROM sessions WHERE user_id = ?", id);
    await run(env, "UPDATE blog_posts SET status = 'rejected' WHERE user_id = ?", id);
    await run(env, "DELETE FROM request_comments WHERE user_id = ?", id);
    await run(env, "DELETE FROM post_comments WHERE user_id = ?", id);
    await run(env, "UPDATE reviews SET status = 'hidden' WHERE voter = ?", `user:${id}`);
  } else if (action === "user.unban") {
    await run(env, "UPDATE users SET banned = 0 WHERE id = ?", id);
  } else if (action === "user.delete") {
    await removeUser(env, id);
  } else if (action === "message.delete") {
    await run(env, "DELETE FROM responses WHERE id = ?", id);
  } else if (action === "chat.send") {
    await sendChat(env, input);
  } else if (action === "chat.seen") {
    await run(env, "UPDATE dev_messages SET seen = 1 WHERE voter = ? AND id <= ? AND from_dev = 0", String(input.to), id);
  } else if (action === "chat.delete") {
    await run(env, "DELETE FROM dev_messages WHERE voter = ?", String(input.to));
  } else if (action === "review.hide") {
    await run(env, "UPDATE reviews SET status = 'hidden' WHERE id = ?", id);
    await take(env, "review", id);
  } else if (action === "review.show") {
    await run(env, "UPDATE reviews SET status = 'shown' WHERE id = ?", id);
    await run(env, "DELETE FROM review_reports WHERE review_id = ?", id);
  } else if (action === "review.delete") {
    await removeReview(env, id);
  } else if (action === "goal.save") {
    const target = Number(input.target);
    if (!Number.isInteger(target) || target < 1 || target > 100_000) throw new ApiError(400, "Write the goal as a number, such as 50");
    await save(env, "goal", { target });
  } else if (action === "broken.fixed" || action === "broken.clear") {
    if (action === "broken.fixed") await reportsWereRight(env, String(input.id));
    await run(env, "DELETE FROM report_senders WHERE response_id IN (SELECT id FROM responses WHERE kind = 'broken' AND prompt_id = ?)", String(input.id));
    await run(env, "DELETE FROM responses WHERE kind = 'broken' AND prompt_id = ?", String(input.id));
  } else if (action === "card.delete") {
    await run(env, "DELETE FROM share_cards WHERE id = ?", String(input.id));
  } else if (action === "picture.delete") {
    await run(env, "DELETE FROM images WHERE id = ?", String(input.id));
  } else if (action === "controls.save") {
    await save(env, "controls", { blockedAppIds: names(input.blockedAppIds), blockedPackages: names(input.blockedPackages) });
  } else if (action === "prompts.save") {
    // Each keeps the time it was first published. A draft has not been yet.
    const before = new Map((await setting(env, "prompts", [])).filter((prompt) => !prompt.paused).map((prompt) => [prompt.id, prompt]));
    const today = new Date().toISOString().slice(0, 10);
    const list = (await promptList(env, input.prompts)).map((prompt) => ({
      ...prompt,
      createdAt: before.has(prompt.id) ? (before.get(prompt.id).createdAt ?? "") : today,
      sentAt: before.has(prompt.id) ? (before.get(prompt.id).sentAt ?? 0) : Date.now(),
    }));
    await save(env, "prompts", list);
  } else {
    throw new ApiError(400, "Unknown action");
  }
  forget(env, "requests", "posts", "approved_apps");
  if (action.startsWith("request.") || action === "edit.delete") {
    await purgeEdge("/catalog/approved");
  }
  return json({ ok: true });
}

// Accepted apps in the shape catalog-pipeline/sources.json uses. The catalog build reads this.
export async function approvedApps(env) {
  const lists = await remember(
    env,
    "approved_apps",
    300_000,
    async () => {
    const [rows, edits] = await Promise.all([
      all(
        env,
        `SELECT submissions.*, approved_at, tv, pc, plan FROM submissions
         LEFT JOIN request_approvals ON submission_id = submissions.id
         LEFT JOIN app_facts ON app_facts.url = submissions.url WHERE status = 'approved' ORDER BY id`,
      ),
      editsByApp(env),
    ]);
    const apps = rows.map((row) => {
      const link = new URL(row.url);
      const parts = link.pathname.split("/").filter(Boolean);
      const kind = { "github.com": "github", "gitlab.com": "gitlab", "codeberg.org": "codeberg", "f-droid.org": "fdroid" }[
        link.hostname
      ];
      const id = appId(row.name) || `app-${row.id}`;
      const edit = edits.get(id);
      const about = edit?.description ?? row.description;
      return {
        id,
        name: edit?.name ?? row.name,
        package: row.package_name || (kind === "fdroid" ? parts.at(-1) : ""),
        category: edit?.category ?? row.category.toLowerCase(),
        author: kind === "fdroid" ? "F-Droid" : parts[0],
        icon: edit?.icon ?? row.icon,
        summary: about.slice(0, 200),
        ...(about.length > 200 && { description: about }),
        license: "FOSS",
        trust: "VERIFIED_SOURCE",
        screenshots: edit?.screenshots ?? JSON.parse(row.screenshots),
        ...(row.tv && { tv: true }),
        ...(row.pc && row.pc !== "[]" && { pc: JSON.parse(row.pc) }),
        // Empty means it was read and replaces no paid plan. Missing means nobody has looked yet.
        ...(row.plan !== null && { plan: row.plan }),
        source:
          kind === "fdroid" ? { kind, package: parts.at(-1) } : { kind, repo: parts.join("/"), asset_keyword: "" },
        added_at: new Date(row.approved_at ?? row.created_at).toISOString().slice(0, 10),
      };
    });
    return { apps, edits: [...edits].map(([id, details]) => ({ id, ...details })) };
  }, { staleFallback: true });
  return json(lists);
}

/** What developers wrote on their own pages, by app id. */
const editsByApp = async (env) =>
  new Map((await all(env, "SELECT app_id, details FROM app_edits ORDER BY app_id")).map((row) => [row.app_id, JSON.parse(row.details)]));

const DATA = "https://raw.githubusercontent.com/sunraku-dev7/handset-data/data/";
// The same files, for when GitHub turns this host's shared addresses away.
const MIRROR = "https://cdn.jsdelivr.net/gh/sunraku-dev7/handset-data@data/";
const cached = { cf: { cacheTtl: 600, cacheEverything: true } };

/** The published catalog (catalog-pipeline/FORMAT.md), with the field names the pages here use. */
async function publishedApps(env) {
  const read = async (name, how = cached, from = env.DATA_URL ?? DATA) => {
    const response = await fetch(from + name, how);
    if (!response.ok) throw new Error(`${response.status} ${from}${name}`);
    return response.json();
  };
  try {
    const list = async (...where) => read(`shelf/all-${(await read("shelf/now.json", ...where)).hash.slice(0, 16)}.json`, ...where);
    const next = (...where) => (error) => {
      console.error("App list:", error.message);
      return list(...where);
    };
    // Right after a refresh the cached name leads to a list that is gone, so the name is asked for again.
    const apps = await list(cached).catch(next({ cf: { cacheTtl: 0 } })).catch(next(cached, env.DATA_URL ?? MIRROR));
    return apps.map((app) => ({ ...app, description: app.about, packageName: app.package, downloadUrl: app.apk, repoUrl: app.page, screenshots: app.shots ?? [] }));
  } catch (error) {
    console.error("App list:", error.message);
    // Until the first shelf is published. Remove together with apps.json.
    return read("apps.json").catch(() => null);
  }
}

const plainLink = (link) => link.toLowerCase().replace(/\/+$/, "");

/** Name, page and package of every app in the store. Empty when the list can't be read, so requests still work. */
export const listedApps = (env) =>
  remember(
    env,
    "listed",
    600_000,
    async () => {
      const read = async (name) => {
        const response = await fetch((env.DATA_URL ?? DATA) + name, cached);
        if (!response.ok) throw new Error(name);
        return response.json();
      };
      // apps.json until the first shelf is published.
      const apps = await read("shelf/known.json").catch(() => read("apps.json"));
      return apps.map((app) => ({
        name: app.name,
        page: plainLink(app.page ?? app.repoUrl ?? ""),
        package: (app.package ?? app.packageName ?? "").toLowerCase(),
      }));
    },
    { staleFallback: true },
  ).catch(() => []);

/**
 * The listed app a link leads to, if any. LinkPreview.listed in the app follows the same rules.
 * A project that was renamed keeps its owner and package. The same package from another owner is a fork, which may be asked for.
 */
export function findListed(apps, url, packageName = "") {
  const link = plainLink(url);
  const onFdroid = (page) => page.startsWith("https://f-droid.org/");
  const owner = (page) => page.split("/").slice(2, 4).join("/");
  const wanted = (packageName || (onFdroid(link) ? link.split("/").at(-1) : "")).toLowerCase();
  return apps.find(
    (app) =>
      app.page === link ||
      (wanted && app.package === wanted && (onFdroid(link) || onFdroid(app.page) || owner(link) === owner(app.page))),
  );
}

// The apps phones can see, so one can be picked and hidden.
// Everything listed, accepted apps first.
export async function allApps(env) {
  const published = await publishedApps(env);
  if (!published) throw new ApiError(502, "Couldn't read the store list. Try again.");
  const accepted = (await (await approvedApps(env)).json()).apps;
  const seen = new Set();
  return [...accepted, ...published].filter((app) => app.id && !seen.has(app.id) && seen.add(app.id));
}

export async function storeApps(env) {
  const apps = (await allApps(env))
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
  const prompts = forPhones(await setting(env, "prompts", [])).map((prompt) =>
    paths[prompt.type] ? { ...prompt, endpointUrl: origin + paths[prompt.type] } : prompt,
  );
  return json({ prompts, chatAt: await setting(env, "chat", 0) });
}

