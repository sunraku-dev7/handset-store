// The small markup blog posts use: "## Heading", "### Smaller heading", "> quote", "- item",
// "1. item", "---", "**bold**", "*italic*", "[words](https://…)" and a picture on its own line as
// "![caption](https://…)". The app reads the same thing in PostMarkup.kt.

export const escapeHtml = (value) =>
  String(value).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

// Plain http is only accepted for a server running on this computer.
const LINK = String.raw`(?:https:\/\/|http:\/\/(?:localhost|127\.0\.0\.1)(?=[:\/]))[^\s)]+`;
const picture = new RegExp(String.raw`^!\[([^\]]*)\]\((${LINK})\)$`);
const INLINE = String.raw`\[([^\]]+)\]\((${LINK})\)|\*\*(.+?)\*\*(?!\*)|\*([^*\s][^*]*)\*`;

function inline(text) {
  const token = new RegExp(INLINE, "g");
  let html = "";
  let at = 0;
  let match;
  while ((match = token.exec(text))) {
    const [all, words, url, bold, italic] = match;
    html += escapeHtml(text.slice(at, match.index));
    if (url) html += `<a href="${escapeHtml(url)}" rel="noopener nofollow ugc" target="_blank">${inline(words)}</a>`;
    else if (bold) html += `<strong>${inline(bold)}</strong>`;
    else html += `<em>${inline(italic)}</em>`;
    at = match.index + all.length;
  }
  return html + escapeHtml(text.slice(at));
}

export function renderMarkup(source) {
  const html = [];
  let tag = "";
  let lines = [];
  const flush = () => {
    if (tag === "p") html.push(`<p>${lines.join("<br>")}</p>`);
    else if (tag === "blockquote") html.push(`<blockquote>${lines.join("<br>")}</blockquote>`);
    else if (tag) html.push(`<${tag}>${lines.map((item) => `<li>${item}</li>`).join("")}</${tag}>`);
    tag = "";
    lines = [];
  };
  const add = (kind, text) => {
    if (tag !== kind) flush();
    tag = kind;
    lines.push(inline(text));
  };
  for (const raw of String(source).split("\n")) {
    const line = raw.trim();
    const image = line.match(picture);
    const numbered = line.match(/^\d{1,3}\. (.*)$/);
    if (!line) flush();
    else if (image) {
      flush();
      const caption = escapeHtml(image[1]);
      html.push(
        `<figure><img src="${escapeHtml(image[2])}" alt="${caption}" loading="lazy">` +
          `${caption && `<figcaption>${caption}</figcaption>`}</figure>`,
      );
    } else if (line === "---") {
      flush();
      html.push("<hr>");
    } else if (/^###? /.test(line)) {
      flush();
      const level = line.startsWith("### ") ? 3 : 2;
      html.push(`<h${level}>${inline(line.slice(level + 1))}</h${level}>`);
    } else if (line.startsWith("> ")) add("blockquote", line.slice(2));
    else if (line.startsWith("- ")) add("ul", line.slice(2));
    else if (numbered) add("ol", numbered[1]);
    else add("p", line);
  }
  flush();
  return html.join("\n");
}
