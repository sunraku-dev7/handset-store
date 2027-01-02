// The page a computer opens to get an app: one button with the right file for it.
import { LOGO } from "./logo.js";
import { CSS, resized, secure } from "./apppage.js";
import { escapeHtml } from "./markup.js";

/**
 * Picks the files. It runs in the visitor's browser, so it is kept as text, and the tests run the same text.
 * pick(names, system, old) gives the best file for "windows", "mac" or "linux", or "". [old] is a Mac with an Intel chip.
 */
export const PICKER = String.raw`
const SKIP = /\.(sha\w*|sig|asc|txt|json|ya?ml|blockmap|zsync|minisig|md5|pem|sbom|apks?|aab|ipa|nupkg|whl|jar|torrent)$|checksums|debug|symbols|source/i;
// Parts for other uses, which are only taken when there is nothing else.
const SIDE = /(^|[-_.])(cli|server|daemon|headless|helper|updater?|plugin|extension|relay|receiver|classic|legacy|minimal|sailfish)(?=[-_.]|$)|origin(?!al)/i;
const KINDS = {
  windows: [/\.exe$/i, /\.msi$/i, /\.msix(bundle)?$/i, /(windows|(^|[-_.])win(32|64)?(?=[-_.])).*\.(zip|7z)$/i],
  mac: [/\.dmg$/i, /\.pkg$/i, /(mac|osx|darwin).*\.(zip|tar\.\w+|tgz)$/i],
  linux: [/\.appimage$/i, /\.flatpak$/i, /\.deb$/i, /\.rpm$/i, /linux.*\.(zip|tar\.\w+|tgz)$/i],
};
const ARM = /(?<![a-z])(win)?arm|aarch|apple-silicon/i;
const OLD = /i[36]86|ia32|win32(?![-_]x64)|[-_.]386|x86(?![-_]?64)|32-?bit|windows7|win7/i;
const ODD = /riscv|loong|ppc|s390|mips/i;
const INTEL = /x86[-_]?64|x64|amd64|intel/i;
// 0 fits, 1 and 2 still open, 3 does not.
function misfit(name, system, old) {
  if (ODD.test(name)) return 3;
  if (/universal/i.test(name)) return 0;
  if (system === "mac") return ARM.test(name) ? (old ? 3 : 0) : INTEL.test(name) ? (old ? 0 : 2) : 1;
  if (ARM.test(name)) return 3;
  return OLD.test(name) ? (system === "windows" ? 2 : 3) : 0;
}
function pick(names, system, old) {
  const usable = names.filter((name) => !SKIP.test(name) && misfit(name, system, old) < 3);
  for (const some of [usable.filter((name) => !SIDE.test(name)), usable]) {
    for (const kind of KINDS[system]) {
      const cost = (name) =>
        misfit(name, system, old) * 10 + (/gui|desktop|tray/i.test(name) ? 0 : 3) + (/portable/i.test(name) ? 2 : 0) + (/setup|install/i.test(name) ? 0 : 1);
      const [best] = some.filter((name) => kind.test(name)).sort((a, b) => cost(a) - cost(b) || a.length - b.length);
      if (best) return best;
    }
  }
  return "";
}`;

const SCRIPT = `${PICKER}
const NAMES = { windows: "Windows", mac: "Mac", linux: "Linux" };
const HOW = [
  [/\\.(exe|msi)$/i, "Open the file when it has downloaded. Windows may say it doesn't know the maker. If you trust this app, choose More info, then Run anyway."],
  [/\\.msix(bundle)?$/i, "Open the file when it has downloaded, then choose Install."],
  [/\\.(dmg|pkg)$/i, "Open the file when it has downloaded, and drag the app into Applications if it asks. If your Mac blocks it and you trust this app, allow it in System Settings, under Privacy & Security."],
  [/\\.appimage$/i, "Right-click the file, choose Properties, allow it to run as a program, then open it."],
  [/\\.(deb|rpm|flatpak)$/i, "Open the file when it has downloaded, and your software store installs it."],
  [/./, "This is a packed folder. Unpack it, then open the app inside."],
];
const $ = (id) => document.getElementById(id);
const { api, backup, kind, pc } = JSON.parse($("app").textContent);
const agent = navigator.userAgent;
const phone = /Android|iPhone|iPad|Mobile/.test(agent);
const here = phone ? "" : /Windows/.test(agent) ? "windows" : /Mac/.test(agent) ? "mac" : /Linux|CrOS|X11/.test(agent) ? "linux" : "";
const ask = (url) => fetch(url, { signal: AbortSignal.timeout(8000) }).then((answer) => (answer.ok ? answer.json() : Promise.reject()));
const files = (release) =>
  (kind === "gitlab"
    ? (release?.assets?.links ?? []).map((link) => ({ name: link.name, url: link.direct_asset_url ?? link.url }))
    : (release?.assets ?? []).map((asset) => ({ name: asset.name, url: asset.browser_download_url }))
  ).filter((file) => file.name && String(file.url).startsWith("https://"));
function link(className, words, url) {
  const a = document.createElement("a");
  Object.assign(a, { className, textContent: words, href: url });
  return a;
}
async function start() {
  let list = [];
  for (const url of [api, backup].filter(Boolean)) {
    list = files(await ask(url).catch(() => null));
    if (list.length) break;
  }
  const names = list.map((file) => file.name);
  const urlOf = (name) => list.find((file) => file.name === name).url;
  const found = [];
  for (const system of pc) {
    const best = pick(names, system, false);
    if (best) found.push({ system, words: NAMES[system], name: best });
    // Browsers don't say which chip a Mac has, so an Intel one gets its own link.
    const intel = system === "mac" ? pick(names, "mac", true) : "";
    if (intel && intel !== best) found.push({ system, words: "older Mac (Intel)", name: intel });
  }
  if (!found.length) return;
  const main = found.find((file) => file.system === here);
  const others = found.filter((file) => file !== main);
  $("maker").hidden = true;
  if (main) {
    $("get").replaceChildren(link("button main", "Download for " + main.words, urlOf(main.name)));
    $("how").textContent = HOW.find(([type]) => type.test(main.name))[1];
  } else {
    $("how").textContent = phone ? "Open this page on your computer, or pick it here." : here ? "There is no " + NAMES[here] + " version. It works on these:" : "Which computer do you have?";
  }
  $("more").replaceChildren(...others.map((file) => link("button", "Download for " + file.words, urlOf(file.name))));
}
start().catch(() => {}).finally(() => { $("wait").hidden = true; $("ready").hidden = false; });
`;

const MORE_CSS = `
#more:not(:empty){margin-top:1.1rem;padding-top:.4rem;border-top:1px solid var(--line)}
#more .button{border-color:var(--line);color:var(--ink);padding:.7rem}
#how{margin-top:.9rem}
.bar{height:4px;margin:1.6rem auto .4rem;max-width:12rem;border-radius:4px;overflow:hidden;background:var(--line)}
.bar::after{content:"";display:block;height:100%;width:40%;border-radius:4px;background:var(--brand);animation:run 1.1s ease-in-out infinite alternate}
@keyframes run{to{transform:translateX(150%)}}
@media(prefers-reduced-motion:reduce){.bar::after{animation:none}}
[hidden]{display:none!important}
`;

/** Where the newest release can be read, and the maker's own page for when it can't. */
export function releaseOf(page) {
  const { hostname, pathname } = new URL(page);
  const project = pathname.replace(/^\/|\/$/g, "");
  if (hostname === "github.com") {
    return { kind: "github", api: `https://api.github.com/repos/${project}/releases/latest`, backup: `/gh/${project}/releases/latest`, maker: `${page.replace(/\/$/, "")}/releases/latest` };
  }
  if (hostname === "gitlab.com") {
    return { kind: "gitlab", api: `https://gitlab.com/api/v4/projects/${encodeURIComponent(project)}/releases/permalink/latest`, backup: "", maker: `${page.replace(/\/$/, "")}/-/releases/permalink/latest` };
  }
  return null;
}

/** [app] has a name, icon, page (its project link) and pc (the systems it runs on). */
export function pcPage(app) {
  const from = app?.pc?.length && secure(app.page) ? releaseOf(app.page) : null;
  const name = from ? app.name : "Handset Store";
  const icon = from && secure(app.icon) ? resized(app.icon, "w=256&h=256") : "";
  // "<" would end the script early.
  const data = from ? JSON.stringify({ kind: from.kind, api: from.api, backup: from.backup, pc: app.pc }).replace(/</g, "\\u003c") : "";
  const nonce = crypto.randomUUID();
  const body =
    `<div class="top"></div><main><div class="card">` +
    (icon || !from ? `<img class="icon" src="${escapeHtml(icon || LOGO)}" alt="">` : `<span class="icon letter" aria-hidden="true">${escapeHtml(name.slice(0, 1).toUpperCase())}</span>`) +
    `<h1>${escapeHtml(name)}</h1>` +
    (from
      ? `<p class="by">for your computer</p>` +
        `<div id="wait" role="status"><div class="bar"></div><p class="hint">Finding the right file…</p></div>` +
        `<div id="ready" aria-live="polite" hidden><div id="get"></div>` +
        `<div id="maker"><p class="hint">We couldn't pick the file for you right now. The maker's page has it.</p><a class="button main" href="${escapeHtml(from.maker)}">Open the maker's page</a></div>` +
        `<p class="hint" id="how"></p><div id="more"></div></div>` +
        `<noscript><a class="button main" href="${escapeHtml(from.maker)}">Open the maker's page</a></noscript>`
      : `<p class="hint">There is no computer version of this app here.</p>`) +
    `</div><footer><img src="${LOGO}" alt="">Handset Store</footer></main>` +
    (from ? `<script type="application/json" id="app">${data}</script><script nonce="${nonce}">${SCRIPT}</script>` : "");
  return new Response(
    `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
      `<meta name="theme-color" content="#1487fc"><meta name="robots" content="noindex"><title>${escapeHtml(from ? `${name} for your computer` : name)}</title>` +
      `<style>${CSS}${MORE_CSS}</style><body>${body}</body></html>`,
    {
      status: from ? 200 : 404,
      headers: {
        "content-type": "text/html; charset=utf-8",
        "content-security-policy":
          `default-src 'none'; script-src 'nonce-${nonce}'; connect-src 'self' https://api.github.com https://gitlab.com; style-src 'unsafe-inline'; img-src https: data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`,
        "x-content-type-options": "nosniff",
      },
    },
  );
}
