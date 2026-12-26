// Shared page shell, and the public page of a published post.
import { escapeHtml, renderMarkup } from "./markup.js";

export const style = `
:root{color-scheme:light dark;--line:#8884;--accent:#0a7aff}
*{box-sizing:border-box}
body{font:17px/1.6 system-ui,sans-serif;max-width:44rem;margin:0 auto;padding:1.25rem}
h1{font-size:1.9rem;line-height:1.2;margin:.2em 0}
h2{font-size:1.45rem;line-height:1.3;margin:1.4em 0 .4em}
h3{font-size:1.15rem;margin:1.2em 0 .3em}
img{max-width:100%;border-radius:12px;display:block;margin:1rem auto}
figure{margin:1.2rem 0}
figure img{margin:0 auto}
figcaption{text-align:center;opacity:.65;font-size:.9rem;margin-top:.4rem}
blockquote{margin:1rem 0;padding:.2rem 0 .2rem 1rem;border-left:3px solid var(--accent);opacity:.85}
hr{border:0;border-top:1px solid var(--line);margin:2rem 0}
a{color:var(--accent)}
.muted{opacity:.65;font-size:.9rem}
input,textarea{width:100%;font:inherit;padding:.7rem .8rem;border:1px solid var(--line);border-radius:10px;background:transparent;color:inherit;margin:.35rem 0}
textarea{min-height:5rem;resize:vertical}
button,.button{font:inherit;padding:.55rem .95rem;border-radius:10px;border:1px solid var(--line);background:transparent;color:inherit;cursor:pointer}
button.main{background:var(--accent);border-color:var(--accent);color:#fff}
button:disabled{opacity:.5;cursor:default}
.row{display:flex;gap:.5rem;flex-wrap:wrap;align-items:center;margin:.5rem 0}
.row .grow{flex:1}
.card{border:1px solid var(--line);border-radius:14px;padding:1rem;margin:.75rem 0}
.avatar{width:3rem;height:3rem;border-radius:50%;object-fit:cover;margin:0;flex:none}
header{display:flex;justify-content:space-between;align-items:center;gap:1rem}
[hidden]{display:none!important}
`;

export const page = (title, body, script = "") =>
  new Response(
    `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
      `<title>${escapeHtml(title)}</title><style>${style}</style><body>${body}${script && `<script>${script}</script>`}</body></html>`,
    {
      headers: {
        "content-type": "text/html; charset=utf-8",
        "content-security-policy":
          `default-src 'none'; style-src 'unsafe-inline'; img-src 'self' https: data: blob:; connect-src 'self'; ` +
          `base-uri 'none'; form-action 'none'; frame-ancestors 'none'${script ? "; script-src 'unsafe-inline'" : ""}`,
        "x-content-type-options": "nosniff",
      },
    },
  );

export const postPage = (post) =>
  page(
    post.title,
    `<h1>${escapeHtml(post.title)}</h1><div class="row">` +
      (post.authorAvatar ? `<img class="avatar" src="${escapeHtml(post.authorAvatar)}" alt="">` : "") +
      `<div><strong>${escapeHtml(post.authorName)}</strong>` +
      (post.authorBio ? `<div class="muted">${escapeHtml(post.authorBio)}</div>` : "") +
      (post.authorLink
        ? `<a class="muted" href="${escapeHtml(post.authorLink)}" rel="noopener nofollow ugc">${escapeHtml(new URL(post.authorLink).hostname)}</a>`
        : "") +
      `</div></div>${renderMarkup(post.body)}`,
  );
