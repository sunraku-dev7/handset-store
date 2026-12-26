// The owner dashboard. The page holds no data: everything is asked for with the owner key.
import { page } from "./web.js";

const body = `
<style>
:root{--bg:#f5f5f7;--surface:#fff;--soft:#f0f0f3;--hover:#e6e6ea;--text:#1d1d1f;--muted:#626268;--line:#00000014;--accent:#0066d6;--on-accent:#fff;--tint:#0066d612;--danger:#c4001a;--ok:#137a37;--warn:#8f5300;--shadow:0 1px 2px #0000000a,0 8px 24px #0000000a}
@media (prefers-color-scheme:dark){:root{--bg:#0b0b0d;--surface:#17171a;--soft:#232327;--hover:#2e2e33;--text:#f5f5f7;--muted:#a1a1a8;--line:#ffffff17;--accent:#4aa3ff;--on-accent:#001a33;--tint:#4aa3ff1f;--danger:#ff6961;--ok:#5cd47f;--warn:#ffb340;--shadow:none}}
body{max-width:none;margin:0;padding:0;background:var(--bg);color:var(--text);font-size:15px;line-height:1.5;-webkit-font-smoothing:antialiased}
h1{font-size:1.85rem;margin:0;letter-spacing:-.025em;line-height:1.2}
h2{font-size:1.02rem;margin:2rem 0 .75rem;letter-spacing:-.01em}
img{margin:0;border-radius:0}
a{color:var(--accent);text-decoration:none}
a:hover{text-decoration:underline}
button,.button{font:inherit;font-weight:550;display:inline-flex;align-items:center;justify-content:center;gap:.45rem;min-height:40px;padding:.4rem 1rem;border:0;border-radius:11px;background:var(--soft);color:inherit;text-decoration:none;cursor:pointer;transition:background-color .16s,transform .12s,filter .16s}
button:hover,.button:hover{background:var(--hover);text-decoration:none}
button:active{transform:scale(.98)}
button.main{background:var(--accent);color:var(--on-accent)}
button.main:hover{background:var(--accent);filter:brightness(1.1)}
button.danger{background:transparent;color:var(--danger)}
button.danger:hover{background:var(--soft)}
button.solid-danger{background:var(--danger);color:var(--surface)}
button.solid-danger:hover{background:var(--danger);filter:brightness(1.1)}
:focus-visible{outline:2px solid var(--accent);outline-offset:2px}
input,textarea,select{width:100%;font:inherit;min-height:44px;padding:.55rem .85rem;border:1px solid var(--line);border-radius:11px;background:var(--soft);color:inherit;margin:0}
input:focus,textarea:focus,select:focus{border-color:var(--accent)}
textarea{min-height:6.5rem}
.muted{color:var(--muted);opacity:1;font-size:.88rem}
svg{width:20px;height:20px;flex:none}

#signin{max-width:23rem;margin:16vh auto 0;padding:2.25rem 1.75rem 1.75rem;border:1px solid var(--line);border-radius:24px;background:var(--surface);box-shadow:var(--shadow);text-align:center}
#signin .mark{margin:0 auto 1rem;width:56px;height:56px;font-size:1.6rem;border-radius:17px}
#signin input{margin:1.25rem 0 .75rem;text-align:center}
#signin button{width:100%;min-height:46px}
.mark{display:grid;place-items:center;width:34px;height:34px;border-radius:10px;background:var(--accent);color:var(--on-accent);font-weight:800}

#app{display:grid;grid-template-columns:16rem minmax(0,1fr);min-height:100vh}
aside{position:sticky;top:0;height:100vh;overflow-y:auto;display:flex;flex-direction:column;gap:2px;padding:1.25rem .85rem;border-right:1px solid var(--line);background:var(--surface)}
.brand{display:flex;gap:.65rem;align-items:center;font-weight:700;font-size:1.05rem;padding:0 .5rem 1rem}
.group{padding:1.1rem .75rem .35rem;color:var(--muted);font-size:.71rem;font-weight:650;text-transform:uppercase;letter-spacing:.08em}
aside button,aside .button{justify-content:flex-start;width:100%;background:transparent;color:var(--muted);gap:.7rem;padding:.4rem .75rem}
aside button:hover,aside .button:hover{background:var(--soft);color:var(--text)}
aside button[aria-current]{background:var(--tint);color:var(--accent);font-weight:650}
.badge{margin-left:auto;min-width:1.4rem;padding:0 .45rem;border-radius:99px;background:var(--accent);color:var(--on-accent);font-size:.74rem;font-weight:700;line-height:1.4rem;text-align:center}
.foot{margin-top:auto;display:flex;flex-direction:column;gap:2px;padding-top:1rem}
main{width:100%;max-width:62rem;margin:0 auto;padding:2.25rem 2rem 6rem}
.top{display:flex;gap:1rem;align-items:flex-start;justify-content:space-between;margin-bottom:1.5rem}
#note{margin:.35rem 0 0;max-width:42rem}
#tools{display:flex;gap:.75rem;flex-wrap:wrap;align-items:center;margin-bottom:1.25rem}
#filters{display:flex;flex-wrap:wrap;gap:2px;padding:3px;border-radius:14px;background:var(--soft)}
#filters:empty{display:none}
#filters button{min-height:36px;background:transparent;color:var(--muted);border-radius:11px}
#filters button[aria-pressed=true]{background:var(--surface);color:var(--text);box-shadow:0 1px 3px #0000002e}
#filters button span{font-size:.76rem;opacity:.7}
#search{max-width:19rem;margin-left:auto;background:var(--surface)}

.card{background:var(--surface);border:1px solid var(--line);border-radius:18px;padding:1.25rem 1.35rem;margin:0 0 .85rem;box-shadow:var(--shadow)}
.head{display:flex;gap:.9rem;align-items:center}
.head>div{min-width:0;flex:1}
.head>.chip{flex:none}
.head a{display:block;overflow-wrap:anywhere}
.title{font-weight:650;font-size:1.05rem;letter-spacing:-.01em;overflow-wrap:anywhere}
.logo{width:52px;height:52px;object-fit:contain;flex:none;border-radius:12px}
.cover{width:88px;height:64px;object-fit:cover;flex:none;border-radius:12px}
.letter{width:46px;height:46px;flex:none;display:grid;place-items:center;border-radius:50%;background:var(--tint);color:var(--accent);font-weight:750;text-transform:uppercase}
.chips{display:flex;gap:.4rem;flex-wrap:wrap;margin-top:.6rem}
.chip{padding:0 .6rem;border-radius:99px;background:var(--soft);color:var(--muted);font-size:.76rem;font-weight:600;line-height:1.55rem;white-space:nowrap}
.chip.ok{color:var(--ok)}
.chip.warn{color:var(--warn)}
.chip.bad{color:var(--danger)}
.chip.blue{color:var(--accent);background:var(--tint)}
.text{white-space:pre-wrap;overflow-wrap:anywhere;margin:.8rem 0 0}
.results label{font-weight:500}
.results progress{display:block;width:100%;height:.6rem;margin-top:.3rem;accent-color:var(--accent)}
.picture{display:block;max-width:100%;max-height:28rem;margin:.85rem 0 0;border-radius:14px}
.shots{display:flex;gap:.55rem;overflow-x:auto;margin:.85rem 0 0}
.shots img{height:10rem;max-width:none;border-radius:12px}
.actions{display:flex;gap:.5rem;flex-wrap:wrap;margin-top:1rem;padding-top:1rem;border-top:1px solid var(--line)}
.spacer{margin-left:auto}
details{margin-top:.85rem}
summary{cursor:pointer;min-height:32px;color:var(--accent);font-weight:550}
details.card>summary{margin:0}
details.card[open]>summary{margin-bottom:.25rem}
.line{display:flex;gap:.75rem;align-items:center;justify-content:space-between;padding:.45rem 0;border-bottom:1px solid var(--line)}
label{display:block;margin-top:.85rem;font-weight:600;font-size:.85rem}
label input,label textarea,label select{margin-top:.3rem;font-weight:400;font-size:.95rem}
form>button{margin-top:1.1rem}

.tiles{display:grid;grid-template-columns:repeat(auto-fill,minmax(12rem,1fr));gap:.85rem}
.tile{display:flex;flex-direction:column;align-items:flex-start;gap:.15rem;text-align:left;padding:1.15rem 1.2rem;border:1px solid var(--line);border-radius:18px;background:var(--surface);box-shadow:var(--shadow)}
.tile:hover{background:var(--surface);border-color:var(--accent)}
.tile i{display:grid;place-items:center;width:36px;height:36px;margin-bottom:.5rem;border-radius:11px;background:var(--tint);color:var(--accent)}
.tile b{font-size:2rem;line-height:1.1;letter-spacing:-.025em;font-variant-numeric:tabular-nums}
.tile.hot{border-color:var(--accent)}
.tile.hot b{color:var(--accent)}
.list{background:var(--surface);border:1px solid var(--line);border-radius:18px;box-shadow:var(--shadow);overflow:hidden}
.item{display:flex;gap:.9rem;align-items:center;padding:.75rem 1.1rem;border-top:1px solid var(--line)}
.item:first-child{border-top:0}
.item>div{min-width:0;flex:1}
.item .title{font-size:.98rem}
.item .muted,.item .title{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.item .logo,.item .letter{width:40px;height:40px}
.more{display:flex;justify-content:center;margin-top:.85rem}
.gallery{display:grid;grid-template-columns:repeat(auto-fill,minmax(12rem,1fr));gap:.85rem}
.gallery .card{margin:0;padding:.75rem;display:flex;flex-direction:column;gap:.4rem}
.gallery img{width:100%;aspect-ratio:4/3;object-fit:cover;border-radius:12px}
.empty{padding:3rem 1rem;text-align:center;color:var(--muted);border:1px dashed var(--line);border-radius:18px}
dialog{width:min(24rem,92vw);padding:1.4rem;border:1px solid var(--line);border-radius:20px;background:var(--surface);color:var(--text);box-shadow:0 24px 64px #0006}
dialog::backdrop{background:#0009;backdrop-filter:blur(3px)}
dialog p{margin:0 0 1.25rem;font-size:1rem;overflow-wrap:anywhere}
dialog div{display:flex;gap:.5rem;justify-content:flex-end}
#message{position:fixed;left:50%;bottom:1.25rem;transform:translateX(-50%);margin:0;padding:.65rem 1.2rem;border-radius:99px;background:var(--text);color:var(--bg);font-weight:550;white-space:nowrap;max-width:92vw;overflow:hidden;text-overflow:ellipsis;box-shadow:0 8px 28px #0005;z-index:5}
#message:empty{display:none}

@media (max-width:52rem){
  #app{display:block}
  aside{position:sticky;height:auto;z-index:4;flex-direction:row;align-items:center;overflow-x:auto;scrollbar-width:none;padding:.5rem .75rem;border-right:0;border-bottom:1px solid var(--line)}
  .brand,.group{display:none}
  aside button,aside .button{width:auto;flex:none;white-space:nowrap}
  .badge{margin-left:.15rem}
  .foot{margin:0;padding:0;flex-direction:row}
  main{padding:1.25rem 1rem 5rem}
  .card{padding:1rem}
  .actions button{padding:.4rem .75rem}
  .spacer{display:none}
  #search{max-width:none;margin:0}
}
@media (prefers-reduced-motion:reduce){*{transition:none!important}}
</style>
<section id="signin">
  <div class="mark" aria-hidden="true">H</div>
  <h1>Handset</h1>
  <p class="muted">Enter your owner key.</p>
  <input id="key" type="password" autocomplete="current-password" aria-label="Owner key">
  <button class="main" id="enter">Open</button>
</section>
<div id="app" hidden>
  <aside>
    <div class="brand"><span class="mark" aria-hidden="true">H</span>Handset</div>
    <nav id="tabs" aria-label="Sections" style="display:contents"></nav>
    <div class="foot">
      <a class="button" href="/write">Write a blog</a>
      <button id="signout">Sign out</button>
    </div>
  </aside>
  <main>
    <div class="top">
      <div><h1 id="title"></h1><p id="note" class="muted"></p></div>
      <button id="refresh">Refresh</button>
    </div>
    <div id="tools">
      <div id="filters" role="group" aria-label="Show"></div>
      <input id="search" type="search" placeholder="Search" aria-label="Search this section">
    </div>
    <div id="view"></div>
  </main>
</div>
<dialog id="confirm" aria-labelledby="question">
  <p id="question"></p>
  <div><button id="no">Cancel</button><button id="yes">Confirm</button></div>
</dialog>
<p id="message" role="status"></p>
`;

// Runs in the browser. Anything people typed is only ever placed with textContent.
const script = `
const $ = (id) => document.getElementById(id);
const CATEGORIES = ["utility","media","productivity","music","customization","privacy","social","reading","development","anime","manga","health","education","browsers"];
const MODERATOR = "Moderators publish blogs without review. They can also approve, edit or delete anyone's blogs and delete anyone's comments.";
let key = sessionStorage.getItem("key") || "";
let data = null;
let tab = "overview";
let filter = "";
let timer = 0;

// Stays up while something is happening, then clears itself.
const say = (text) => {
  clearTimeout(timer);
  $("message").textContent = text;
  if (text && !text.endsWith("...")) timer = setTimeout(() => { $("message").textContent = ""; }, 4000);
};

function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.flat().filter((child) => child !== null && child !== false && child !== undefined));
  return node;
}

function icon(path) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  const shape = document.createElementNS("http://www.w3.org/2000/svg", "path");
  for (const [name, value] of Object.entries({ viewBox: "0 0 24 24", fill: "none", stroke: "currentColor", "stroke-width": "1.8", "stroke-linecap": "round", "stroke-linejoin": "round", "aria-hidden": "true" })) svg.setAttribute(name, value);
  shape.setAttribute("d", path);
  svg.append(shape);
  return svg;
}

async function api(method, path, body) {
  const response = await fetch(path, {
    method,
    headers: { authorization: "Bearer " + key, "content-type": "application/json" },
    body: body && JSON.stringify(body),
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    if (response.status === 401) signOut();
    throw new Error(result.error || "Something went wrong");
  }
  return result;
}

async function load() {
  data = await api("GET", "/admin/data");
  sessionStorage.setItem("key", key);
  $("signin").hidden = true;
  $("app").hidden = false;
  draw();
}

function signOut() {
  key = "";
  data = null;
  sessionStorage.removeItem("key");
  $("view").replaceChildren();
  $("signin").hidden = false;
  $("app").hidden = true;
}

function ask(question) {
  const box = $("confirm");
  $("question").textContent = question;
  $("yes").className = /^(Delete|Block|Remove|Hide)/.test(question) ? "solid-danger" : "main";
  box.returnValue = "";
  box.showModal();
  return new Promise((resolve) => { box.onclose = () => resolve(box.returnValue === "yes"); });
}

async function act(change, question) {
  if (question && !(await ask(question))) return;
  say("Saving...");
  try {
    await api("POST", "/admin/action", change);
    await load();
    say("Done");
  } catch (error) {
    say(error.message);
  }
}

const button = (label, change, question, look) =>
  el("button", { textContent: label, className: look ?? (question ? "danger" : ""), onclick: () => act(change, question) });

const day = (ms) => new Date(ms).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
const chip = (text, tone) => el("span", { className: "chip " + (tone || ""), textContent: text });
const chips = (...items) => el("div", { className: "chips" }, ...items);
const actions = (...items) => el("div", { className: "actions" }, ...items);
const letter = (name) => el("span", { className: "letter", textContent: (name || "?").slice(0, 1) });
const heading = (lead, title, under, end) => el("div", { className: "head" }, lead, el("div", {}, el("div", { className: "title", textContent: title }), under), end);
const card = (...children) => el("article", { className: "card" }, ...children);
const plural = (number, word) => number + " " + word + (number === 1 ? "" : "s");
// The app's icon, or its first letter when there is none or it fails to load.
function logo(app) {
  if (!app.icon) return letter(app.name);
  const image = el("img", { className: "logo", src: app.icon, alt: "", loading: "lazy" });
  image.onerror = () => image.replaceWith(letter(app.name));
  return image;
}
const fold = (title, ...content) => el("details", {}, el("summary", { textContent: title }), ...content);
const panel = (title, content) => el("details", { className: "card" }, el("summary", { textContent: title }), content);
const matches = (item) => JSON.stringify(item).toLowerCase().includes($("search").value.trim().toLowerCase());
const listOf = (items, draw, empty) => {
  const shown = items.filter(matches).map(draw);
  return shown.length ? shown : [el("div", { className: "empty", textContent: $("search").value.trim() ? "Nothing matches your search." : empty })];
};

function field(form, name, label, value = "", tag = "input", type = "text") {
  const input = el(tag, { name, value });
  if (tag === "input") input.type = type;
  form.append(el("label", {}, label, input));
  return input;
}

function choice(form, name, label, options, value) {
  const select = el("select", { name }, ...options.map(([option, words]) => el("option", { value: option, textContent: words })));
  if (value) select.value = value;
  form.append(el("label", {}, label, select));
  return select;
}

function form(label, fill, submit) {
  const node = el("form");
  fill(node);
  node.append(el("button", { className: "main", textContent: label }));
  node.onsubmit = (event) => { event.preventDefault(); submit(Object.fromEntries(new FormData(node))); };
  return node;
}

function appForm(label, app, submit, withLink) {
  return form(label, (node) => {
    if (withLink) field(node, "url", "Project link (GitHub, GitLab, Codeberg or F-Droid)", "", "input", "url").required = true;
    field(node, "name", "Name", app.name).required = true;
    field(node, "packageName", "Package name, such as org.example.app (optional)", app.package_name);
    field(node, "description", "Description", app.description, "textarea");
    const categories = app.category && !CATEGORIES.includes(app.category.toLowerCase()) ? [...CATEGORIES, app.category.toLowerCase()] : CATEGORIES;
    choice(node, "category", "Category", categories.map((name) => [name, name[0].toUpperCase() + name.slice(1)]), (app.category || "utility").toLowerCase());
  }, submit);
}

const STATUS = { pending: ["Waiting", "warn"], approved: ["Accepted", "ok"], rejected: ["Turned down", ""], blocked: ["Blocked", "bad"] };

function requestCard(app) {
  const id = app.id;
  const shots = JSON.parse(app.screenshots);
  const [status, tone] = STATUS[app.status] || [app.status, ""];
  return card(
    heading(
      logo(app),
      app.name,
      el("a", { className: "muted", href: app.url, textContent: app.url.replace("https://", ""), target: "_blank", rel: "noopener noreferrer" }),
      chip(status, tone),
    ),
    chips(
      chip(app.category),
      chip(plural(app.votes, "vote"), app.votes ? "blue" : ""),
      app.reports ? chip(plural(app.reports, "report"), "bad") : null,
      chip(day(app.created_at)),
    ),
    app.description ? el("p", { className: "text", textContent: app.description }) : null,
    app.note ? el("p", { className: "text muted", textContent: "Note to you: " + app.note }) : null,
    shots.length ? el("div", { className: "shots" }, shots.map((src) => el("img", { src, alt: "Screenshot", loading: "lazy" }))) : null,
    app.comments.length
      ? fold(
          app.comments.length + (app.comments.length === 1 ? " comment" : " comments"),
          app.comments.map((comment) =>
            el("div", { className: "line" },
              el("span", { textContent: comment.author + ": " + comment.body }),
              button("Delete", { action: "comment.delete", id: comment.id }, "Delete this comment?"))),
        )
      : null,
    fold("Edit details", appForm("Save", app, (values) => act({ action: "request.edit", id, ...values }))),
    actions(
      app.status !== "approved" ? button("Accept", { action: "request.approve", id }, "", "main") : null,
      app.status === "pending" ? button("Turn down", { action: "request.reject", id }) : null,
      app.status !== "pending" ? button("Back to waiting", { action: "request.reopen", id }) : null,
      app.reports ? button("Clear reports", { action: "request.clearReports", id }) : null,
      el("span", { className: "spacer" }),
      app.status !== "blocked" ? button("Block", { action: "request.block", id }, "Block " + app.name + "? Nobody can suggest it again.") : null,
      button("Delete", { action: "request.delete", id }, "Delete " + app.name + " and its votes?"),
    ),
  );
}

// A blog's text with its picture lines shown as pictures.
function postText(body) {
  const picture = /!\\[([^\\]]*)\\]\\((https?:\\/\\/[^\\s)]+)\\)/g;
  const nodes = [];
  let done = 0;
  for (const found of body.matchAll(picture)) {
    const words = body.slice(done, found.index).trim();
    if (words) nodes.push(el("p", { className: "text", textContent: words }));
    nodes.push(el("img", { className: "picture", src: found[2], alt: found[1] || "Picture", loading: "lazy" }));
    done = found.index + found[0].length;
  }
  const rest = body.slice(done).trim();
  if (rest) nodes.push(el("p", { className: "text", textContent: rest }));
  return nodes;
}

const POST = { pending: ["Waiting", "warn"], approved: ["Published", "ok"], rejected: ["Not published", ""] };

function postCard(post) {
  const id = post.id;
  const [status, tone] = POST[post.status] || [post.status, ""];
  const cover = postText(post.body).find((node) => node.tagName === "IMG");
  if (cover) cover.className = "cover";
  return card(
    heading(letter(post.author), post.title, el("div", { className: "muted", textContent: "by " + post.author + " · " + day(post.created_at) }), cover),
    chips(chip(status, tone), chip(plural(post.likes, "like"), post.likes ? "blue" : "")),
    fold("Read", postText(post.body)),
    actions(
      post.status !== "approved" ? button("Publish", { action: "post.approve", id }, "", "main") : null,
      post.status !== "rejected" ? button(post.status === "approved" ? "Take down" : "Turn down", { action: "post.reject", id }) : null,
      post.status === "approved" ? el("a", { className: "button", href: "/p/" + id, textContent: "Open page", target: "_blank" }) : null,
      el("span", { className: "spacer" }),
      button("Delete", { action: "post.delete", id }, "Delete the post " + post.title + "?"),
    ),
  );
}

function userCard(user) {
  const id = user.id;
  const who = user.username;
  return card(
    heading(letter(who), who, el("div", { className: "muted", textContent: plural(user.posts, "blog") + " · joined " + day(user.created_at) }),
      user.banned ? chip("Blocked", "bad") : user.trusted ? chip("Moderator", "blue") : null),
    actions(
      user.banned ? null : user.trusted
        ? button("Remove moderator", { action: "user.untrust", username: who })
        : button("Make moderator", { action: "user.trust", username: who }, "Make " + who + " a moderator? " + MODERATOR, ""),
      user.banned
        ? button("Unblock", { action: "user.unban", id })
        : button("Block", { action: "user.ban", id }, "Block " + who + "? They are signed out and their posts are taken down."),
      el("span", { className: "spacer" }),
      button("Delete account", { action: "user.delete", id }, "Delete " + who + " with all their posts, cards and pictures? This cannot be undone."),
    ),
  );
}

// The store name is reserved, so this is the only place its account is made.
function ownerAccount() {
  return panel("Your sunraku account", form("Set password", (node) => {
    const input = field(node, "password", "Password (8 characters or more). Creates the account, or changes its password.", "", "input", "password");
    input.required = true;
    input.minLength = 8;
    input.autocomplete = "new-password";
  }, (values) => act({ action: "owner.account", ...values }, "Set this password for sunraku? Anyone signed in as sunraku is signed out.")));
}

const savePrompts = (prompts, question) => act({ action: "prompts.save", prompts }, question);
const KINDS = { announcement: "Announcement", poll: "Poll", feedback: "Ask for feedback" };

function newPrompt() {
  let choices;
  const node = form("Send to all phones", (form) => {
    const kind = choice(form, "type", "Kind", Object.entries(KINDS));
    field(form, "title", "Title").required = true;
    field(form, "body", "Message", "", "textarea");
    choices = field(form, "options", "Poll choices, one per line", "", "textarea").parentNode;
    choices.hidden = true;
    kind.onchange = () => { choices.hidden = kind.value !== "poll"; };
    field(form, "expiresAt", "Last day it shows (leave empty to keep it up)", "", "input", "date");
    const extra = el("div");
    field(extra, "ctaLabel", "Button words");
    field(extra, "ctaUrl", "Button link, starting with https://", "", "input", "url");
    form.append(fold("Add a button", extra));
  }, (values) => savePrompts(
    [...data.prompts, { ...values, options: values.options.split("\\n").map((line) => line.trim()).filter(Boolean) }],
    "Send \\"" + values.title + "\\" to every phone?",
  ));
  return panel("New announcement", node);
}

// Each choice of a poll with how many picked it.
function results(prompt) {
  const votes = data.tallies.filter((row) => row.prompt_id === prompt.id);
  const total = votes.reduce((sum, row) => sum + row.total, 0);
  return el("div", { className: "results" },
    el("div", { className: "muted", textContent: total + (total === 1 ? " vote" : " votes") }),
    ...prompt.options.map((option) => {
      const picked = votes.find((row) => row.choice === option)?.total || 0;
      return el("label", {}, option + ": " + picked, el("progress", { max: total || 1, value: picked }));
    }),
  );
}

// Changing the date on a card saves it, so a poll can be closed or kept open longer.
function lastDay(prompt) {
  const input = el("input", { type: "date", value: prompt.expiresAt || "" });
  input.onchange = () => savePrompts(data.prompts.map((other) => (other.id === prompt.id ? { ...other, expiresAt: input.value } : other)));
  return el("label", {}, "Last day it shows", input);
}

const today = () => new Date().toLocaleDateString("sv");

const promptCard = (prompt) => card(
  heading(null, prompt.title, null, chip(KINDS[prompt.type] || prompt.type, "blue")),
  chips(
    prompt.createdAt ? chip("Sent " + prompt.createdAt) : null,
    prompt.expiresAt ? chip(prompt.expiresAt < today() ? "Ended " + prompt.expiresAt : "Until " + prompt.expiresAt, prompt.expiresAt < today() ? "warn" : "") : null,
  ),
  prompt.body ? el("p", { className: "text", textContent: prompt.body }) : null,
  prompt.type === "poll" ? results(prompt) : null,
  lastDay(prompt),
  actions(el("button", {
    textContent: "Remove",
    className: "danger",
    onclick: () => savePrompts(data.prompts.filter((other) => other.id !== prompt.id), "Remove " + prompt.title + "?"),
  })),
);

// The store list is large, so it is only asked for when Hidden apps is opened.
let apps = null;
let appsError = "";
let appsLoading = false;
let shownApps = 40;

async function loadApps() {
  if (appsLoading) return;
  appsLoading = true;
  try { apps = (await api("GET", "/admin/apps")).apps; } catch (error) { appsError = error.message; }
  appsLoading = false;
  if (data && tab === "hidden") draw();
}

// Every store app, marked when hidden, plus hidden entries that are no longer in the list.
function appRows() {
  const { blockedAppIds: ids, blockedPackages: packages } = data.controls;
  const listed = (apps || []).map((app) => ({ ...app, hidden: ids.includes(app.id) || packages.includes(app.package) }));
  const unknown = [
    ...ids.filter((id) => !listed.some((app) => app.id === id)).map((id) => ({ id, name: id })),
    ...packages.filter((name) => !listed.some((app) => app.package === name)).map((name) => ({ package: name, name })),
  ];
  return [...unknown.map((app) => ({ ...app, hidden: true })), ...listed];
}

const saveHidden = (next, question) => act({ action: "controls.save", ...data.controls, ...next }, question);

function appRow(app) {
  const { blockedAppIds: ids, blockedPackages: packages } = data.controls;
  return el("div", { className: "item" },
    logo(app),
    el("div", {},
      el("div", { className: "title", textContent: app.name }),
      el("div", { className: "muted", textContent: [app.author, app.category?.toLowerCase(), app.package].filter(Boolean).join(" · ") })),
    app.hidden
      ? el("button", { textContent: "Show again", onclick: () => saveHidden({
          blockedAppIds: ids.filter((id) => id !== app.id),
          blockedPackages: packages.filter((name) => name !== app.package),
        }) })
      : el("button", { className: "danger", textContent: "Hide", onclick: () => saveHidden({ blockedAppIds: [...ids, app.id] }, "Hide " + app.name + " from every phone?") }),
  );
}

function hiddenApps(rows) {
  if (!apps && !appsError) {
    loadApps();
    return [el("div", { className: "empty", textContent: "Loading the store list..." })];
  }
  const words = $("search").value.trim().toLowerCase();
  const found = rows.filter((app) => [app.name, app.author, app.id, app.package].join(" ").toLowerCase().includes(words));
  const manual = panel("Hide by package name", form("Hide it", (node) => field(node, "value", "Package name, such as org.example.app").required = true, ({ value }) => {
    const name = value.trim();
    if (name) saveHidden({ blockedPackages: [...data.controls.blockedPackages, name] }, "Hide " + name + " from every phone?");
  }));
  return [
    appsError ? card(el("div", { textContent: appsError }), el("button", { textContent: "Try again", onclick: () => { appsError = ""; draw(); } })) : null,
    found.length
      ? el("div", { className: "list" }, found.slice(0, shownApps).map(appRow))
      : el("div", { className: "empty", textContent: words ? "No app matches your search." : filter === "hidden" ? "No app is hidden." : "No apps to show." }),
    found.length > shownApps
      ? el("div", { className: "more" }, el("button", { textContent: "Show more (" + (found.length - shownApps) + " left)", onclick: () => { shownApps += 80; draw(); } }))
      : null,
    manual,
  ].filter(Boolean);
}

const count = (items, test) => items.filter(test).length;
const waitingApps = () => count(data.requests, (r) => r.status === "pending");
const waitingPosts = () => count(data.posts, (p) => p.status === "pending");
// One entry per reported app, newest report first.
function brokenApps() {
  const byApp = new Map();
  for (const report of data.messages.filter((m) => m.kind === "broken")) {
    if (!byApp.has(report.prompt_id)) byApp.set(report.prompt_id, []);
    byApp.get(report.prompt_id).push(report);
  }
  return [...byApp].map(([id, reports]) => ({ id, reports }));
}
const feedback = () => data.messages.filter((m) => m.kind !== "broken");
const total = (items, key) => items.reduce((sum, item) => sum + item[key], 0);

function overview() {
  const tile = (label, value, section, show, hot) => el("button", {
    className: "tile" + (hot && value ? " hot" : ""),
    onclick: () => go(section, show),
  }, el("i", {}, icon(sections[section].icon)), el("b", { textContent: value }), el("span", { className: "muted", textContent: label }));
  const row = (lead, title, under, ...buttons) => el("div", { className: "item" },
    lead, el("div", {}, el("div", { className: "title", textContent: title }), el("div", { className: "muted", textContent: under })), ...buttons);
  const waiting = [
    ...data.requests.filter((r) => r.status === "pending").slice(0, 4).map((r) => row(logo(r), r.name, "App request · " + plural(r.votes, "vote"),
      el("button", { textContent: "Open", onclick: () => go("requests", "pending") }),
      button("Accept", { action: "request.approve", id: r.id }, "", "main"))),
    ...data.posts.filter((p) => p.status === "pending").slice(0, 4).map((p) => row(letter(p.author), p.title, "Blog by " + p.author,
      el("button", { textContent: "Read", onclick: () => go("posts", "pending") }),
      button("Publish", { action: "post.approve", id: p.id }, "", "main"))),
  ];
  const liked = data.posts.filter((p) => p.likes).sort((a, b) => b.likes - a.likes).slice(0, 5);
  return [
    el("div", { className: "tiles" },
      tile("Apps waiting", waitingApps(), "requests", "pending", true),
      tile("Blogs waiting", waitingPosts(), "posts", "pending", true),
      tile("Broken apps", brokenApps().length, "broken", "", true),
      tile("Reported apps", count(data.requests, (r) => r.reports > 0), "requests", "reported", true),
    ),
    el("h2", { textContent: "Waiting for you" }),
    waiting.length ? el("div", { className: "list" }, waiting) : el("div", { className: "empty", textContent: "You're all caught up." }),
    liked.length ? el("h2", { textContent: "Most liked blogs" }) : null,
    liked.length ? el("div", { className: "list" }, liked.map((p) => row(letter(p.author), p.title, "by " + p.author, chip(plural(p.likes, "like"), "blue")))) : null,
    el("h2", { textContent: "So far" }),
    el("div", { className: "tiles" },
      tile("Accepted apps", count(data.requests, (r) => r.status === "approved"), "requests", "approved"),
      tile("Published blogs", count(data.posts, (p) => p.status === "approved"), "posts", "approved"),
      tile("Blog likes", total(data.posts, "likes"), "posts", "approved"),
      tile("Accounts", data.users.length, "users"),
      tile("Feedback", feedback().length, "messages"),
      tile("Pictures, MB", (total(data.pictures, "size") / 1048576).toFixed(1), "pictures"),
    ),
  ].filter(Boolean);
}

// Each section: where it sits in the menu, what it says, its filters and what it lists.
const sections = {
  overview: { name: "Overview", icon: "M3 11l9-8 9 8M5 10v10h14V10", view: overview },
  requests: {
    group: "Review", name: "App requests", icon: "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM16.5 13v7M13 16.5h7",
    note: "Apps people want in the store. Accepted apps appear on phones at the next refresh.",
    badge: waitingApps,
    filters: [["pending", "Waiting"], ["reported", "Reported"], ["approved", "Accepted"], ["rejected", "Turned down"], ["blocked", "Blocked"]],
    of: (r, show) => (show === "reported" ? r.reports > 0 : r.status === show),
    items: () => data.requests,
    view: (shown) => [
      panel("Add an app yourself", appForm("Add", {}, (values) => act({ action: "request.add", ...values }), true)),
      ...listOf(shown, requestCard, "Nothing here."),
    ],
  },
  broken: {
    group: "Review", name: "Broken apps", icon: "M12 4l9 16H3zM12 10v4M12 17v.5",
    note: "Apps phones could not download or install. Clear one after you have fixed it.",
    badge: () => brokenApps().length,
    view: () => listOf(brokenApps(), ({ id, reports }) => card(
      el("div", { className: "title", textContent: id + " · " + plural(reports.length, "report") }),
      ...reports.slice(0, 5).map((r) => el("div", { className: "muted",
        textContent: [r.message, r.device_model, "Android SDK " + r.android_sdk, day(r.created_at)].filter(Boolean).join(" · ") })),
      actions(button("Clear", { action: "broken.clear", id }, "Clear the reports for " + id + "?")),
    ), "No app has been reported."),
  },
  posts: {
    group: "Review", name: "Blogs", icon: "M5 3h10l4 4v14H5zM9 12h6M9 16h6M9 8h3",
    note: "Blogs from accounts that are not moderators wait here until you publish them.",
    badge: waitingPosts,
    filters: [["pending", "Waiting"], ["approved", "Published"], ["rejected", "Not published"]],
    of: (p, show) => p.status === show,
    items: () => data.posts,
    view: (shown) => listOf(shown, postCard, "Nothing here."),
  },
  users: {
    group: "People", name: "Accounts", icon: "M12 12a4 4 0 100-8 4 4 0 000 8zM4 21a8 8 0 0116 0",
    note: MODERATOR,
    filters: [["all", "Everyone"], ["trusted", "Moderators"], ["banned", "Blocked"]],
    of: (u, show) => show === "all" || !!u[show],
    items: () => data.users,
    view: (shown) => [ownerAccount(), ...listOf(shown, userCard, "No accounts here.")],
  },
  messages: {
    group: "People", name: "Feedback", icon: "M4 5h16v11H9l-5 4z",
    note: "Feedback sent from phones. Poll answers are on each poll under Announcements.",
    view: () => listOf(feedback(), (m) => card(
      el("p", { className: "text", style: "margin:0", textContent: m.message }),
      chips([data.prompts.find((p) => p.id === m.prompt_id)?.title, m.app_version, m.device_model, day(m.created_at)].filter(Boolean).map((text) => chip(text))),
      actions(button("Delete", { action: "message.delete", id: m.id }, "Delete this message?")),
    ), "No messages yet."),
  },
  prompts: {
    group: "Store", name: "Announcements", icon: "M4 10v4h3l8 5V5l-8 5zM18 9a4 4 0 010 6",
    note: "Popups and polls shown on every phone.",
    view: () => [newPrompt(), ...listOf([...data.prompts].reverse(), promptCard, "Nothing is being shown.")],
  },
  hidden: {
    group: "Store", name: "Hidden apps", icon: "M3 3l18 18M10.6 6.2A9 9 0 0121 12a13 13 0 01-2.4 3M6.5 7.5A13 13 0 003 12a9 9 0 0012.5 5",
    note: "Hidden apps leave every phone the next time the store opens.",
    filters: [["store", "In the store"], ["hidden", "Hidden"]],
    of: (app, show) => app.hidden === (show === "hidden"),
    items: () => appRows(),
    view: hiddenApps,
  },
  pictures: {
    group: "Uploads", name: "Pictures", icon: "M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15 9h.01",
    note: "Pictures people added to their blogs.",
    view: () => {
      const shown = listOf(data.pictures, (p) => card(
        el("img", { src: "/img/" + p.id, alt: "Uploaded picture", loading: "lazy" }),
        el("div", { className: "muted", textContent: p.author + " · " + Math.round(p.size / 1024) + " KB · " + day(p.created_at) }),
        button("Delete", { action: "picture.delete", id: p.id }, "Delete this picture? Posts that use it will show a gap."),
      ), "No pictures yet.");
      return shown[0].className === "empty" ? shown : [el("div", { className: "gallery" }, shown)];
    },
  },
  cards: {
    group: "Uploads", name: "Share cards", icon: "M5 4h14v16H5zM9 9h6M9 13h6",
    note: "Lists of apps people shared as a link.",
    view: () => listOf(data.cards, (c) => card(
      heading(letter(c.author), c.title, chips(chip("by " + c.author), chip(day(c.created_at)))),
      actions(
        el("a", { className: "button", href: "/c/" + c.id, textContent: "Open", target: "_blank" }),
        button("Delete", { action: "card.delete", id: c.id }, "Delete the card " + c.title + "?")),
    ), "No share cards yet."),
  },
};

function go(name, show) {
  tab = name;
  filter = show || "";
  shownApps = 40;
  $("search").value = "";
  say("");
  draw();
  scrollTo(0, 0);
}

function draw() {
  const menu = [];
  let group = "";
  for (const [name, section] of Object.entries(sections)) {
    if (section.group && section.group !== group) menu.push(el("div", { className: "group", textContent: (group = section.group) }));
    const waiting = section.badge ? section.badge() : 0;
    const item = el("button", { onclick: () => go(name) }, icon(section.icon), section.name, waiting ? el("span", { className: "badge", textContent: waiting }) : null);
    if (name === tab) item.setAttribute("aria-current", "page");
    menu.push(item);
  }
  $("tabs").replaceChildren(...menu);
  // On a phone the menu is one scrolling row, so the open section is brought into view.
  $("tabs").querySelector("[aria-current]")?.scrollIntoView({ block: "nearest", inline: "nearest" });

  const section = sections[tab];
  $("title").textContent = section.name;
  $("note").textContent = section.note || "";
  $("tools").hidden = tab === "overview";
  if (section.filters && !filter) filter = section.filters[0][0];
  $("filters").replaceChildren(...(section.filters || []).map(([show, words]) => {
    const size = count(section.items(), (item) => section.of(item, show));
    const item = el("button", { onclick: () => { filter = show; shownApps = 40; draw(); } }, words, el("span", { textContent: size }));
    item.setAttribute("aria-pressed", show === filter);
    return item;
  }));
  $("view").replaceChildren(...section.view(section.filters ? section.items().filter((item) => section.of(item, filter)) : undefined));
}

const open = async () => {
  say("");
  try { await load(); } catch (error) { say(error.message); }
};
$("enter").onclick = () => { key = $("key").value.trim(); $("key").value = ""; open(); };
$("key").onkeydown = (event) => { if (event.key === "Enter") $("enter").click(); };
$("signout").onclick = signOut;
$("no").onclick = () => $("confirm").close("no");
$("yes").onclick = () => $("confirm").close("yes");
$("refresh").onclick = async () => {
  apps = null;
  appsError = "";
  say("Refreshing...");
  try { await load(); say("Up to date"); } catch (error) { say(error.message); }
};
$("search").oninput = () => { shownApps = 40; draw(); };
if (key) open();
`;

export const dashboardPage = () => page("Dashboard", body, script);
