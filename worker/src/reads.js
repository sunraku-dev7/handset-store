// Reads a project once to learn what nobody filled in: whether it also runs on a TV or a computer,
// and which paid plan it can stand in for. The owner can change the answers, and those are then kept.
import jobs from "../../app/src/main/assets/jobs.json" with { type: "json" };
import prices from "../../app/src/main/assets/prices.json" with { type: "json" };
import { releases } from "./github.js";
import { appId, rawFiles } from "./shared.js";

/** The paid plans a page can name, as the owner picks them. */
export const PLANS = Object.entries(prices).map(([key, price]) => ({ key, name: price.serviceLabel })).sort((a, b) => a.name.localeCompare(b.name));
export const SYSTEMS = ["windows", "mac", "linux"];

// Checked by hand, app by app.
const CHECKED = {
  ...Object.fromEntries(Object.entries(prices).flatMap(([key, price]) => (price.saves ?? []).map((id) => [id, key]))),
  // Accepted apps, which prices.json cannot name: it only knows the catalog inside the app.
  "droid-stream": "netflix",
  "mochy-music": "yt_music",
  potify: "spotify",
  sozo: "netflix",
  spotishit: "spotify",
  streamlah: "netflix",
};
// One Android file for phones and TVs, and no public code to read the TV marker from. Its release notes say so.
const TV_TOO = new Set(["vysetvdownloads"]);
const RULES = jobs.map((job) => ({ ...job, rule: new RegExp(job.apps, "i") }));

// What an app says first is what it is. Later sentences list extras, such as ad blocking in a video player.
const OPENING = 30;

/** The job a text is about: the one named first, in its first two sentences. */
function jobIn(text, id) {
  const sentences = text.split(/(?<=[.!?])\s+|\n+/).filter((part) => part.trim()).slice(0, 2);
  for (const [i, sentence] of sentences.entries()) {
    const found = RULES.filter((job) => !job.skip?.includes(id)).map((job) => ({ job, at: sentence.search(job.rule) }))
      .filter(({ at }) => at >= 0 && (i === 0 || at < OPENING))
      .sort((a, b) => a.at - b.at)[0];
    if (found) return found.job;
  }
  return null;
}

/** The plan in prices.json the app can replace, or "" when it replaces none. Looks at the name, then the description, then the readme. */
export function planFor(name, description, readme = "") {
  const id = appId(name);
  const checked = CHECKED[id];
  if (checked) return checked;
  for (const text of [name, description, readme]) {
    const job = jobIn(text, id);
    if (job?.partly?.includes(id)) return "";
    if (job?.plan === "spotify" && /\b(yt|youtube) ?music\b/i.test(text)) return "yt_music";
    if (job) return prices[job.plan] ? job.plan : "";
  }
  return "";
}

/** The first plain sentences of a readme, without its badges, headings and pictures. */
export function readmeWords(markdown) {
  return markdown
    .replace(/```[\s\S]*?```|<!--[\s\S]*?-->/g, " ")
    .replace(/!\[[^\]]*\]\([^)]*\)|<[^>]+>/g, " ")
    .replace(/\[([^\]]*)\]\([^)]*\)/g, "$1")
    .split(/\n\s*\n/)
    .map((part) => part.replace(/[*_`]/g, "").replace(/\s+/g, " ").trim())
    .filter((part) => part.length >= 40 && !/^[#|>=-]/.test(part))
    .slice(0, 2)
    .join("\n")
    .slice(0, 600);
}

/** Computer systems a release has files for. catalog-pipeline/platforms.py has the same rules. */
export function systemsOf(names) {
  const files = names.join("|").toLowerCase();
  const found = [];
  if (/\.(exe|msi|msix)\b|(windows|[-_.]win(32|64)?(?=[-_.]))[^|]*\.zip/.test(files)) found.push("windows");
  if (/\.dmg\b|(mac|darwin)[^|]*\.(zip|tar\.gz|pkg)/.test(files)) found.push("mac");
  // A lone Linux archive is mostly a server or a kernel, so it counts only next to another system.
  if (/\.(appimage|deb|rpm|flatpak)\b/.test(files) || (found.length && /linux[^|]*\.(tar\.\w+|zip)/.test(files))) found.push("linux");
  return found;
}

const TV_FILE = /(?<![a-z])(android)?tv(?![a-z])/i;

/** Whether there is a TV file beside the one for phones. An app with TV in its name has it in every file. */
export function tvFile(names) {
  const apks = names.filter((name) => /\.apk$/i.test(name));
  return apks.some((name) => TV_FILE.test(name)) && apks.some((name) => !TV_FILE.test(name));
}

const DEVICE = "(?:(?:google|android|fire|apple) ?tvs?|android(?: (?:phones?|tablets?))?|phones?|tablets?|tvs?|wear ?os|ios|iphones?|ipad(?:os)?|windows|linux|mac(?:os)?|web)(?: ?\\([^)]*\\))?";
const DEVICES = new RegExp(`\\b${DEVICE}(?:(?: ?[,/&|·+] ?| and )+${DEVICE})+`, "gi");

/** Devices a description lists together, as in "for Android, Android TV, Windows and Linux". One alone may mean anything. */
export function devicesIn(description) {
  const words = description.replace(/\s+/g, " ").replace(/, (and|&) /g, ", ");
  // Without Android in it, the list is about something else, such as what an emulator runs.
  const lists = (words.match(DEVICES) ?? []).join(" | ").toLowerCase().split(" | ").filter((list) => /android|phone/.test(list)).join(" ");
  const pc = [/windows/, /\bmac/, /linux/].flatMap((rule, i) => (rule.test(lists) ? [SYSTEMS[i]] : []));
  return { tv: /(?<!apple ?)tvs?\b/.test(lists), pc };
}

const NOT_APP = /(^|\/)(androidTest|test|samples?|examples?|demo|build|node_modules|third_party)\//i;
// Where the manifest mostly is, for when GitHub won't list a project's files.
const USUAL = ["app", "android/app", "androidApp", "tv", "app-tv", "src/android/app", "mobile/android/app"].map((folder) => `${folder}/src/main/AndroidManifest.xml`).concat("android/AndroidManifest.xml");

const read = async (url, headers = {}) => {
  const response = await fetch(url, { headers: { "user-agent": "handset-store-worker", ...headers }, signal: AbortSignal.timeout(8000) }).catch(() => null);
  return response?.ok ? response.text().catch(() => "") : "";
};

/** The app's own folder, as the link to its icon shows it. */
const besideIcon = (icon) => {
  const folder = icon?.match(/^https:\/\/raw\.githubusercontent\.com\/[^/]+\/[^/]+\/(?:refs\/heads\/)?[^/]+\/(.+\/src\/main)\/res\//)?.[1];
  return folder ? [`${decodeURI(folder)}/AndroidManifest.xml`] : [];
};

async function manifestPaths(env, project, icon) {
  const token = env.GITHUB_TOKEN ? { authorization: `Bearer ${env.GITHUB_TOKEN}` } : {};
  const answer = await read(`https://api.github.com/repos/${project}/git/trees/HEAD?recursive=1`, token);
  let tree;
  try {
    tree = JSON.parse(answer).tree;
  } catch {}
  if (!tree) return [...new Set([...besideIcon(icon), ...USUAL])];
  return tree
    .map((file) => file.path)
    .filter((path) => path.endsWith("AndroidManifest.xml") && !NOT_APP.test(path))
    .sort((a, b) => Number(b.includes("src/main")) - Number(a.includes("src/main")) || a.length - b.length)
    .slice(0, 6);
}

const TV_PART = /(?<![a-z])(android)?tv(?![a-z])|leanback|television/i;

/**
 * Whether the files people download open on a TV: a leanback launcher is what puts an app on a TV's home screen.
 * One only in a TV part beside the phone app does not count: that is an app of its own, and may never have come out.
 */
export function tvMarker(manifests) {
  const found = manifests.filter(({ text }) => text);
  const marked = found.filter(({ text }) => text.replace(/<!--[\s\S]*?-->/g, "").includes("LEANBACK_LAUNCHER"));
  const apart = marked.length > 0 && marked.every(({ path }) => TV_PART.test(path)) && found.some(({ path }) => !TV_PART.test(path));
  return marked.length > 0 && !apart;
}

/** What the newest full release has for a computer, and the files of every recent release. */
async function releaseFiles(env, url) {
  const { hostname, pathname } = new URL(url);
  if (hostname === "gitlab.com") {
    const answer = await read(`https://gitlab.com/api/v4/projects/${encodeURIComponent(pathname.slice(1))}/releases?per_page=5`);
    const list = (answer ? JSON.parse(answer) : []).map((release) => (release.assets?.links ?? []).map((link) => link.name));
    return { all: list.flat(), pc: systemsOf(list[0] ?? []) };
  }
  if (hostname !== "github.com") return { all: [] };
  const list = await (await releases(env, ...pathname.slice(1).split("/"), false)).json();
  const names = (release) => (release?.assets ?? []).map((asset) => asset.name);
  return { all: list.flatMap(names), pc: systemsOf(names(list.find((release) => !release.prerelease))) };
}

/** What a project's own files and words say. */
export async function readProject(env, { url, name, description, icon }) {
  const base = rawFiles(url);
  const project = url.startsWith("https://github.com/") ? url.slice("https://github.com/".length) : "";
  const [readme, manifests, files] = await Promise.all([
    base ? read(`${base}README.md`) : "",
    base ? (project ? manifestPaths(env, project, icon) : Promise.resolve(USUAL)).then((paths) => Promise.all(paths.map(async (path) => ({ path, text: await read(base + encodeURI(path)) })))) : [],
    releaseFiles(env, url).catch(() => ({ all: [] })),
  ]);
  const said = devicesIn(description);
  // Words alone are not enough for a computer: people are sent to the newest release, so it has to have a file for them.
  const pc = files.all.length ? files.pc : base ? said.pc : [];
  return { tv: tvMarker(manifests) || said.tv || tvFile(files.all) || TV_TOO.has(appId(name)), pc, plan: planFor(name, description, readmeWords(readme)) };
}

export const saveFacts = (env, url, { tv, pc, plan }, fixed) =>
  env.DB.prepare(
    `INSERT INTO app_facts (url, tv, pc, plan, fixed, read_at) VALUES (?, ?, ?, ?, ?, ?)
     ON CONFLICT (url) DO UPDATE SET tv = excluded.tv, pc = excluded.pc, plan = excluded.plan, fixed = excluded.fixed, read_at = excluded.read_at`,
  )
    .bind(url, tv ? 1 : 0, JSON.stringify(pc), plan, fixed ? 1 : 0, Date.now())
    .run();

/** Reads apps nobody has looked at yet, newest first. One at a time, as one run may only ask for so many pages. */
export async function readNewApps(env, most = 1) {
  const { results } = await env.DB.prepare(
    `SELECT url, name, description, icon FROM submissions
     WHERE status IN ('pending', 'approved') AND NOT EXISTS (SELECT 1 FROM app_facts WHERE app_facts.url = submissions.url)
     ORDER BY status = 'pending', id DESC LIMIT ?`,
  )
    .bind(most)
    .all();
  for (const app of results) await saveFacts(env, app.url, await readProject(env, app), false);
  return results.length;
}
