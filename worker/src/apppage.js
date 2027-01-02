// The page a shared app link opens. Chat apps read the og: tags for their preview card.
import { LOGO } from "./logo.js";
import { escapeHtml } from "./markup.js";

// Repositories serve SVG as plain text, and screenshots are often huge, so both go through the resizer.
export const resized = (url, size) => `https://wsrv.nl/?output=webp&${size}&url=${encodeURIComponent(url)}`;
export const secure = (url) => String(url ?? "").startsWith("https://");

export const CSS = `
:root{color-scheme:light dark;--bg:#f3f6fc;--card:#fff;--ink:#101528;--soft:#5b6478;--line:#e3e8f2;--brand:#1487fc;--deep:#17224f}
@media(prefers-color-scheme:dark){:root{--bg:#0a0e1a;--card:#121829;--ink:#eef1f8;--soft:#9aa4bb;--line:#232c44}}
*{box-sizing:border-box;margin:0}
body{font:16px/1.55 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;background:var(--bg);color:var(--ink);padding-bottom:2rem}
.top{height:190px;background:linear-gradient(160deg,var(--brand),var(--deep))}
main{max-width:30rem;margin:-110px auto 0;padding:0 1rem}
.card{background:var(--card);border:1px solid var(--line);border-radius:28px;padding:1.5rem;text-align:center;box-shadow:0 18px 50px rgba(9,20,60,.18);animation:rise .45s ease-out both}
.icon{width:112px;height:112px;border-radius:26px;object-fit:cover;box-shadow:0 10px 28px rgba(9,20,60,.22)}
.letter{display:inline-grid;place-items:center;background:var(--brand);color:#fff;font-size:3rem;font-weight:700}
h1{font-size:1.7rem;line-height:1.2;margin-top:.9rem;overflow-wrap:anywhere}
.by{color:var(--soft)}
.tag{display:inline-block;margin-top:.6rem;padding:.15rem .8rem;border:1px solid var(--line);border-radius:99px;font-size:.8rem;color:var(--soft);text-transform:capitalize}
.button{display:block;margin-top:.75rem;padding:.9rem;border-radius:16px;font-weight:650;text-decoration:none;border:1.5px solid var(--brand);color:var(--brand)}
.button.main{margin-top:1.3rem;background:var(--brand);color:#fff}
.button:active{transform:scale(.98)}
.button:focus-visible{outline:3px solid var(--ink);outline-offset:2px}
.hint{margin-top:.7rem;font-size:.85rem;color:var(--soft)}
section{margin-top:1.5rem}
h2{font-size:1rem;margin-bottom:.6rem}
.shots{display:flex;gap:.75rem;overflow-x:auto;scroll-snap-type:x mandatory;padding-bottom:.75rem}
.shots img{height:420px;max-width:80vw;border-radius:20px;border:1px solid var(--line);background:var(--card);scroll-snap-align:start}
.about{white-space:pre-line;overflow-wrap:anywhere;color:var(--soft)}
footer{display:flex;justify-content:center;align-items:center;gap:.5rem;margin-top:2rem;color:var(--soft);font-size:.85rem}
footer img{width:28px;height:28px;border-radius:8px}
@keyframes rise{from{opacity:0;transform:translateY(16px)}}
@media(prefers-reduced-motion:reduce){.card{animation:none}}
`;

/** Without an app, [waiting] says why there is none yet. */
export function appPage(app, link, waiting = "") {
  const name = app?.name ?? "Handset Store";
  const own = app?.id === "handset-store";
  let summary = String(app?.summary || app?.description || (app ? "" : waiting || "This app isn't listed here."));
  // The catalog cuts long descriptions mid-word.
  if (summary.length > 200 && !/[.!?)]$/.test(summary)) summary = `${summary.slice(0, summary.lastIndexOf(" "))}…`;
  const icon = secure(app?.icon) ? resized(app.icon, "w=256&h=256") : "";
  const picture = own || !app ? LOGO : icon;
  const shots = (Array.isArray(app?.screenshots) ? app.screenshots : []).filter(secure).slice(0, 8);
  const meta = (property, value) => (value ? `<meta property="${property}" content="${escapeHtml(value)}">` : "");
  const body =
    `<div class="top"></div><main><div class="card">` +
    (picture
      ? `<img class="icon" src="${escapeHtml(picture)}" alt="">`
      : `<span class="icon letter" aria-hidden="true">${escapeHtml(name.slice(0, 1).toUpperCase())}</span>`) +
    `<h1>${escapeHtml(name)}</h1>` +
    (app?.author ? `<p class="by">by ${escapeHtml(app.author)}</p>` : "") +
    (app?.category ? `<span class="tag">${escapeHtml(app.category)}</span>` : "") +
    (app
      ? `<a class="button main" href="handset://app/${encodeURIComponent(app.id)}">Open in Handset Store</a>` +
        `<a class="button" href="/get">Get Handset Store</a>` +
        `<p class="hint">New here? Install the store first, then open this link again.</p>`
      : `<p class="hint">${escapeHtml(summary)}</p><a class="button main" href="/get">Get Handset Store</a>`) +
    `</div>` +
    (shots.length
      ? `<section><h2>Screenshots</h2><div class="shots">` +
        shots.map((url) => `<img src="${escapeHtml(resized(url, "h=840"))}" alt="Screenshot of ${escapeHtml(name)}" loading="lazy">`).join("") +
        `</div></section>`
      : "") +
    (app && summary ? `<section><h2>About</h2><p class="about">${escapeHtml(summary)}</p></section>` : "") +
    `<footer><img src="${LOGO}" alt="">Handset Store</footer></main>`;
  return new Response(
    `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
      `<meta name="theme-color" content="#1487fc"><title>${escapeHtml(name)}</title>` +
      meta("og:title", name) + meta("og:description", summary.slice(0, 160)) + meta("og:image", icon) + meta("og:url", link) +
      `<style>${CSS}</style><body>${body}</body></html>`,
    {
      status: app || waiting ? 200 : 404,
      headers: {
        "content-type": "text/html; charset=utf-8",
        "content-security-policy":
          "default-src 'none'; style-src 'unsafe-inline'; img-src https: data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
        "x-content-type-options": "nosniff",
      },
    },
  );
}
