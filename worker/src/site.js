// Pages for people who do not have the app yet: a list of apps from a friend, and free apps that can
// take the place of a paid one. Also the badge developers put on their project page.
import { resized, secure, CSS } from "./apppage.js";
import { BADGE } from "./badge.js";
import { remember } from "./cache.js";
import { storedId } from "./ids.js";
import { LOGO } from "./logo.js";
import { escapeHtml } from "./markup.js";
import { allApps } from "./owner.js";
import { ApiError } from "./shared.js";

const PRICES = "https://raw.githubusercontent.com/sunraku-dev7/handset-store/main/app/src/main/assets/prices.json";
// These sell shows, music or books. No app replaces that, so they get no page.
const SELLS_CONTENT = new Set([
  "netflix", "prime_video", "hotstar", "sonyliv", "crunchyroll", "audible", "spotify", "yt_music", "apple_music", "soundcloud", "pandora",
]);
// Changed copies of the paid app itself are not a different app.
const isChanged = (app) => /-(morphe|reseam|revanced)$/.test(app.id) || !!app.choices || app.repo === "nullcpy/rvb";

const LIST_CSS = `${CSS}
.list{list-style:none;padding:0;text-align:left;margin-top:1rem}
.list li{border-top:1px solid var(--line)}
.list a{display:flex;gap:.9rem;align-items:center;padding:.8rem 0;color:inherit;text-decoration:none;min-height:48px}
.list img,.list .letter{width:48px;height:48px;border-radius:12px;flex:none;font-size:1.3rem;object-fit:cover}
.list b{display:block;overflow-wrap:anywhere}
.list small{color:var(--soft);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.lead{margin-top:.6rem;color:var(--soft)}
`;

const appRow = (app, link) => {
  const icon = secure(app.icon) ? resized(app.icon, "w=96&h=96") : "";
  const about = String(app.summary || app.description || app.about || "").split("\n")[0].slice(0, 140);
  return (
    `<li><a href="${escapeHtml(link)}">` +
    (icon ? `<img src="${escapeHtml(icon)}" alt="" loading="lazy">` : `<span class="icon letter" aria-hidden="true">${escapeHtml(app.name.slice(0, 1).toUpperCase())}</span>`) +
    `<span><b>${escapeHtml(app.name)}</b><small>${escapeHtml(about)}</small></span></a></li>`
  );
};

function page({ title, description, url, body, index = true }) {
  return new Response(
    `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
      `<meta name="theme-color" content="#1487fc"><title>${escapeHtml(title)}</title>` +
      `<meta name="description" content="${escapeHtml(description)}">` +
      (index ? `<link rel="canonical" href="${escapeHtml(url)}">` : `<meta name="robots" content="noindex">`) +
      `<meta property="og:title" content="${escapeHtml(title)}"><meta property="og:description" content="${escapeHtml(description)}">` +
      `<style>${LIST_CSS}</style><body><div class="top"></div><main><div class="card"><img class="icon" src="${LOGO}" alt="">${body}</div>` +
      `<footer>Handset Store</footer></main></body></html>`,
    {
      headers: {
        "content-type": "text/html; charset=utf-8",
        "cache-control": "public, max-age=3600",
        "content-security-policy":
          "default-src 'none'; style-src 'unsafe-inline'; img-src https: data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
        "x-content-type-options": "nosniff",
      },
    },
  );
}

/** Apps someone picked for a friend. The list is in the link, so nothing about it is kept here. */
export async function friendPage(env, request, list) {
  const wanted = [...new Set(list.split(".").map(storedId))].slice(0, 50);
  const byId = new Map((await allApps(env)).map((app) => [storedId(app.id), app]));
  const apps = wanted.map((id) => byId.get(id)).filter(Boolean);
  if (!apps.length) throw new ApiError(404, "These apps aren't in the store");
  const count = apps.length === 1 ? "1 app" : `${apps.length} apps`;
  const open = `handset://plan/v1=${apps.map((app) => encodeURIComponent(app.id)).join(".")}`;
  return page({
    title: `${count} picked for your phone`,
    description: apps.map((app) => app.name).join(", ").slice(0, 160),
    url: request.url,
    index: false,
    body:
      `<h1>${count} picked for you</h1><p class="lead">First get Handset Store. Then come back and open the list.</p>` +
      `<a class="button main" href="/get">1. Get Handset Store</a><a class="button" href="${escapeHtml(open)}">2. Open the list</a>` +
      `<ul class="list">${apps.map((app) => appRow(app, `/a/${encodeURIComponent(app.id)}`)).join("")}</ul>`,
  });
}

/** Paid apps that an open app in the store can replace, by the name in the address. */
const replaced = (env) =>
  remember(
    env,
    "replaced",
    3_600_000,
    async () => {
      const response = await fetch(env.PRICES_URL ?? PRICES, { cf: { cacheTtl: 3600, cacheEverything: true } });
      if (!response.ok) throw new ApiError(502, "This page isn't ready. Try again later.");
      const prices = await response.json();
      const byId = new Map((await allApps(env)).map((app) => [app.id, app]));
      return Object.entries(prices)
        .filter(([key]) => !SELLS_CONTENT.has(key))
        .map(([key, price]) => ({
          slug: key.replaceAll("_", "-"),
          name: price.serviceLabel,
          cost: price.currencies?.USD?.planBasis ?? "",
          checked: price.lastVerifiedDate ?? "",
          apps: (price.saves ?? []).map((id) => byId.get(id)).filter((app) => app && !isChanged(app)),
        }))
        .filter((entry) => entry.apps.length);
    },
    { staleFallback: true },
  );

export async function freePage(env, request, slug) {
  const all = await replaced(env);
  const { origin } = new URL(request.url);
  if (!slug) {
    return page({
      title: "Free apps that replace paid ones",
      description: `Open apps for Android that can take the place of ${all.slice(0, 4).map((entry) => entry.name).join(", ")} and more.`,
      url: `${origin}/free`,
      body:
        `<h1>Free apps that replace paid ones</h1><p class="lead">Pick what you pay for today.</p><ul class="list">` +
        all
          .map(
            (entry) =>
              `<li><a href="/free/${entry.slug}"><span><b>${escapeHtml(entry.name)}</b><small>${escapeHtml(
                [entry.cost, entry.apps.length === 1 ? "1 free app" : `${entry.apps.length} free apps`].filter(Boolean).join(" · "),
              )}</small></span></a></li>`,
          )
          .join("") +
        `</ul><a class="button main" href="/get">Get Handset Store</a>`,
    });
  }
  const entry = all.find((one) => one.slug === slug);
  if (!entry) throw new ApiError(404, "No such page");
  const cost = entry.cost ? `${entry.name} costs ${entry.cost}${entry.checked ? ` (checked ${entry.checked})` : ""}. ` : "";
  const some = entry.apps.length === 1 ? "This app is" : `These ${entry.apps.length} apps are`;
  return page({
    title: `Free alternatives to ${entry.name} for Android`,
    description: `${cost}${some} free and open source: ${entry.apps.slice(0, 5).map((app) => app.name).join(", ")}.`.slice(0, 200),
    url: `${origin}/free/${slug}`,
    body:
      `<h1>Free alternatives to ${escapeHtml(entry.name)}</h1><p class="lead">${escapeHtml(cost)}${some} free, and anyone can read the code. They may not do everything ${escapeHtml(entry.name)} does.</p>` +
      `<ul class="list">${entry.apps.map((app) => appRow(app, `/a/${encodeURIComponent(app.id)}`)).join("")}</ul>` +
      `<a class="button main" href="/get">Get Handset Store</a><p class="hint">It installs these apps and keeps them up to date. <a href="/free">See more free apps</a></p>`,
  });
}

export async function siteMap(env, request) {
  const { origin } = new URL(request.url);
  const links = ["/free", ...(await replaced(env)).map((entry) => `/free/${entry.slug}`)];
  return new Response(
    `<?xml version="1.0" encoding="UTF-8"?><urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${links.map((link) => `<url><loc>${origin}${link}</loc></url>`).join("")}</urlset>`,
    { headers: { "content-type": "application/xml", "cache-control": "public, max-age=86400" } },
  );
}

export const robots = (env, request) =>
  new Response(`User-agent: *\nDisallow: /admin\nDisallow: /s/\nSitemap: ${new URL(request.url).origin}/sitemap.xml\n`, {
    headers: { "content-type": "text/plain", "cache-control": "public, max-age=86400" },
  });

export const badge = () =>
  new Response(BADGE, { headers: { "content-type": "image/svg+xml", "cache-control": "public, max-age=86400", "x-content-type-options": "nosniff" } });
