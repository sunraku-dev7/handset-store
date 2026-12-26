// The page for writing posts. Used in a browser, and inside the app with ?app=1.
import { page } from "./web.js";

const body = `
<style>
.bar{position:sticky;top:0;z-index:1;display:flex;gap:.35rem;overflow-x:auto;padding:.5rem 0;background:Canvas;border-bottom:1px solid var(--line)}
.bar button{flex:none;white-space:nowrap;min-width:44px;min-height:44px;padding:.4rem .7rem}
#title{border:0;font-size:1.8rem;font-weight:700;padding:.5rem 0}
#editor{min-height:45vh;outline:none;padding:.5rem 0 5rem;overflow-wrap:anywhere}
#editor:empty::before,#editor>p:only-child:has(>br:only-child)::before{content:"Tell your story. Drop or paste pictures anywhere.";opacity:.45}
#editor figure{position:relative}
#editor figure input{border:0;text-align:center;font-size:.9rem}
#editor figure button{position:absolute;top:.5rem;right:.5rem;background:#000b;color:#fff;border:0}
#editor figure.sending img{opacity:.4}
.publish{position:sticky;bottom:0;background:Canvas;padding:.6rem 0;margin:0}
</style>
<header id="top"><h1>Write</h1><div class="row"><span id="who" class="muted"></span><button id="signout" hidden>Sign out</button></div></header>
<p id="message" class="muted" role="status"></p>

<section id="signin" class="card">
  <p>Posting needs an account. There is no email, just a name and a password.</p>
  <input id="username" placeholder="Username" autocomplete="username" aria-label="Username">
  <input id="password" type="password" placeholder="Password (8 characters or more)" autocomplete="current-password" aria-label="Password">
  <div class="row"><button class="main" id="login">Sign in</button><button id="register">Create account</button></div>
</section>

<section id="key" class="card" hidden>
  <p><strong>Save this recovery key.</strong> It is the only way back in if you forget your password, and it is shown once.</p>
  <p id="keytext"></p>
  <button class="main" id="keydone">I saved it</button>
</section>

<section id="writing" hidden>
  <div class="bar" role="toolbar" aria-label="Formatting">
    <button data-block="p">Text</button><button data-block="h2">Heading</button><button data-block="h3">Small heading</button>
    <button data-do="bold" aria-label="Bold"><b>B</b></button><button data-do="italic" aria-label="Italic"><i>I</i></button>
    <button id="link">Link</button><button id="picture">Picture</button>
    <button data-block="blockquote">Quote</button><button data-do="insertUnorderedList">Bullets</button>
    <button data-do="insertOrderedList">Numbers</button><button id="divider">Divider</button>
    <button data-do="undo">Undo</button><button data-do="redo">Redo</button>
  </div>
  <div id="linkbar" class="row" hidden>
    <input id="linkurl" class="grow" type="url" placeholder="Paste the link, https://..." aria-label="Link address">
    <button class="main" id="addlink">Add link</button>
  </div>
  <input id="file" type="file" accept="image/*" multiple hidden>
  <input id="title" placeholder="Title" maxlength="120" aria-label="Title">
  <input id="app" list="applist" placeholder="Tag an app this is about (up to 5, optional)" aria-label="Tag an app">
  <datalist id="applist"></datalist>
  <div id="tags" class="row"></div>
  <div id="editor" contenteditable="true" role="textbox" aria-multiline="true" aria-label="Post"></div>
  <div class="row publish"><button id="clear">Start over</button><span class="grow"></span><button class="main" id="publish">Publish</button></div>
</section>

<section id="extras" hidden>
  <details id="profile" class="card">
    <summary>Your profile</summary>
    <div class="row"><img id="avatar" class="avatar" alt="Your picture" hidden><button id="avatarpick">Choose picture</button></div>
    <input id="avatarfile" type="file" accept="image/*" hidden>
    <input id="name" placeholder="Name shown on your posts" maxlength="40" aria-label="Name">
    <textarea id="bio" placeholder="A line or two about you" maxlength="200" aria-label="About you"></textarea>
    <input id="website" placeholder="Your link, https:// (optional)" maxlength="300" aria-label="Your link">
    <button class="main" id="saveprofile">Save profile</button>
  </details>
  <div id="mine" hidden><h2>Your posts</h2><div id="posts"></div></div>
  <div id="review" hidden><h2>Waiting for your review</h2><div id="waiting"></div></div>
</section>
`;

// Runs in the browser. What people type only reaches the page through textContent, the
// editable area itself, or HTML the server has escaped.
const script = `
const $ = (id) => document.getElementById(id);
const query = new URLSearchParams(location.search);
const inApp = query.has("app");
let token = localStorage.getItem("token") || "";
let editing = null;
let user = "";
let avatar = "";
let range = null;

async function api(method, path, body, type) {
  const headers = {};
  if (token) headers.authorization = "Bearer " + token;
  if (body !== undefined) headers["content-type"] = type || "application/json";
  const response = await fetch(path, { method, headers, body: body === undefined || type ? body : JSON.stringify(body) });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    if (response.status === 401 && token && !path.startsWith("/auth/")) signOut();
    throw new Error(data.error || "Something went wrong");
  }
  return data;
}

const say = (text) => { $("message").textContent = text; if (text) $("message").scrollIntoView({ block: "nearest" }); };
const run = (work) => async (...args) => { say(""); try { await work(...args); } catch (error) { say(error.message); } };

function signOut() {
  token = "";
  localStorage.removeItem("token");
  refresh();
}

function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children);
  return node;
}

// ---- the editor itself ----

const editor = $("editor");

function figure(src, caption = "") {
  const node = el("figure", { contentEditable: "false" });
  const input = el("input", { value: caption, placeholder: "Add a caption", maxLength: 150 });
  input.setAttribute("aria-label", "Caption");
  input.oninput = keep;
  node.append(
    el("img", { src, alt: caption }),
    el("button", { textContent: "Remove", onclick: () => { node.remove(); keep(); } }),
    input,
  );
  return node;
}

// Turns saved HTML from the server into something that can be edited.
function fill(html) {
  editor.innerHTML = html;
  for (const saved of editor.querySelectorAll("figure")) {
    const image = saved.querySelector("img");
    saved.replaceWith(figure(image.getAttribute("src"), image.alt));
  }
  if (!editor.lastElementChild || editor.lastElementChild.tagName !== "P") editor.append(el("p", {}, el("br")));
}

function inline(node) {
  if (node.nodeType === 3) return node.textContent.replace(/\\u00a0/g, " ");
  if (node.nodeName === "BR") return "\\n";
  const inner = [...node.childNodes].map(inline).join("");
  const wrap = (mark) => (inner.trim() ? inner.replace(/^(\\s*)([\\s\\S]*?)(\\s*)$/, "$1" + mark + "$2" + mark + "$3") : inner);
  if (node.nodeName === "B" || node.nodeName === "STRONG") return wrap("**");
  if (node.nodeName === "I" || node.nodeName === "EM") return wrap("*");
  const href = node.nodeName === "A" && node.getAttribute("href");
  if (href && inner.trim()) return "[" + inner + "](" + href + ")";
  return inner;
}

// What is on screen, written in the markup that gets saved.
function markup(root = editor) {
  const blocks = [];
  let loose = "";
  const push = (text) => { if (text.trim()) blocks.push(text.trim()); };
  const flush = () => { push(loose); loose = ""; };
  const prefixed = (mark, text) => text.split("\\n").filter((line) => line.trim()).map((line) => mark + line.trim()).join("\\n");
  for (const node of root.childNodes) {
    const tag = node.nodeName;
    if (tag === "FIGURE") {
      flush();
      const caption = node.querySelector("input").value.replace(/[\\[\\]\\n]/g, " ").trim();
      const src = node.querySelector("img").getAttribute("src");
      if (!src.startsWith("blob:")) blocks.push("![" + caption + "](" + src + ")");
    } else if (tag === "HR") { flush(); blocks.push("---"); }
    else if (tag === "H2") { flush(); push(prefixed("## ", inline(node))); }
    else if (tag === "H3") { flush(); push(prefixed("### ", inline(node))); }
    else if (tag === "BLOCKQUOTE") { flush(); push(prefixed("> ", inline(node))); }
    else if (tag === "UL" || tag === "OL") {
      flush();
      push([...node.children].map((item, i) => (tag === "UL" ? "- " : i + 1 + ". ") + inline(item).replace(/\\n/g, " ").trim()).join("\\n"));
    } else if (tag === "P" || tag === "DIV") {
      flush();
      // Browsers sometimes put lists or headings inside a paragraph.
      if ([...node.children].some((child) => /^(UL|OL|H2|H3|BLOCKQUOTE|FIGURE|HR)$/.test(child.nodeName))) push(markup(node));
      else push(inline(node));
    } else loose += inline(node);
  }
  flush();
  return blocks.join("\\n\\n");
}

// ---- the apps a post is about ----

let apps = [];
let tags = [];
// Some store names carry a footnote star that nobody would type.
const plain = (name) => name.replace(/\\*+$/, "");
const appName = (id) => plain(apps.find((app) => app.id === id)?.name || id);

function showTags() {
  $("tags").replaceChildren(...tags.map((id) => button(appName(id) + " ×", () => {
    tags = tags.filter((other) => other !== id);
    showTags();
    keep();
  })));
}

async function loadApps() {
  apps = (await api("GET", "/apps").catch(() => ({ apps: [] }))).apps;
  $("applist").replaceChildren(...apps.map((app) => el("option", { value: plain(app.name) })));
}

$("app").onchange = () => {
  const wanted = $("app").value.trim().toLowerCase();
  if (!wanted) return;
  const found = apps.find((app) => plain(app.name).toLowerCase() === wanted);
  if (!found) return say("No app in the store is called that. Pick one from the list.");
  if (tags.length >= 5 && !tags.includes(found.id)) return say("A post can tag 5 apps.");
  say("");
  if (!tags.includes(found.id)) tags.push(found.id);
  $("app").value = "";
  showTags();
  keep();
};

// The draft stays on this device until it is published.
function keep() {
  if (!user) return;
  localStorage.setItem("draft", JSON.stringify({ user, editing, title: $("title").value, body: markup(), tags }));
}

// Remember where the cursor was, since choosing a file or a link moves it away.
document.addEventListener("selectionchange", () => {
  const selection = getSelection();
  if (selection.rangeCount && editor.contains(selection.anchorNode)) range = selection.getRangeAt(0).cloneRange();
});

function restore() {
  const current = getSelection();
  // The cursor is still in the text: leave it alone.
  if (current.rangeCount && editor.contains(current.anchorNode)) {
    range = current.getRangeAt(0).cloneRange();
    return;
  }
  editor.focus();
  if (!range) return;
  getSelection().removeAllRanges();
  getSelection().addRange(range);
}

// Pictures and dividers go between paragraphs, after the one being written.
function place(node) {
  const current = getSelection();
  if (current.rangeCount && editor.contains(current.anchorNode)) range = current.getRangeAt(0);
  let at = range && range.startContainer;
  while (at && at.parentNode !== editor) at = at.parentNode;
  editor.insertBefore(node, at ? at.nextSibling : null);
  let next = node.nextElementSibling;
  if (!next || next.tagName !== "P") {
    next = el("p", {}, el("br"));
    editor.insertBefore(next, node.nextSibling);
  }
  range = document.createRange();
  range.setStart(next, 0);
  range.collapse(true);
  editor.focus();
  getSelection().removeAllRanges();
  getSelection().addRange(range);
  if (at && at.textContent.trim() === "" && !at.querySelector("img") && at.tagName === "P") at.remove();
}

// Pictures are made smaller here, so uploads stay quick and within the size limit.
async function shrink(file, longest) {
  const image = await createImageBitmap(file);
  const scale = Math.min(1, longest / Math.max(image.width, image.height));
  const canvas = el("canvas", { width: Math.round(image.width * scale), height: Math.round(image.height * scale) });
  const context = canvas.getContext("2d");
  context.drawImage(image, 0, 0, canvas.width, canvas.height);
  const save = (type, quality) => new Promise((done) => canvas.toBlob(done, type, quality));
  const sharp = await save("image/webp", 0.85);
  // Safari cannot write WebP. JPEG has no transparency, so it gets a white back.
  if (sharp.type !== "image/webp") {
    context.globalCompositeOperation = "destination-over";
    context.fillStyle = "#fff";
    context.fillRect(0, 0, canvas.width, canvas.height);
    return save("image/jpeg", 0.85);
  }
  // Quality 1 is lossless in Chrome, which wins for screenshots and logos.
  const exact = await save("image/webp", 1);
  const best = exact.size < sharp.size ? exact : sharp;
  return best.size <= 900 * 1024 ? best : save("image/webp", 0.8);
}

// The picture shows right away, faded until the upload finishes.
const addPictures = run(async (files) => {
  for (const file of files) {
    if (!file.type.startsWith("image/")) continue;
    const local = URL.createObjectURL(file);
    const node = figure(local);
    node.className = "sending";
    place(node);
    try {
      const picture = await shrink(file, 1600);
      const { url } = await api("POST", "/images", picture, picture.type);
      node.querySelector("img").src = url;
      node.className = "";
    } catch (error) {
      node.remove();
      throw error;
    } finally {
      URL.revokeObjectURL(local);
    }
    keep();
  }
});

for (const item of document.querySelectorAll(".bar button")) {
  // Keeps the text selected while the button is pressed.
  item.onmousedown = (event) => event.preventDefault();
}
// Turning a line into a list or heading rebuilds it, and the browser loses the cursor.
function caretSpot() {
  const selection = getSelection();
  if (!selection.isCollapsed || !editor.contains(selection.anchorNode) || selection.anchorNode === editor) return null;
  let block = selection.anchorNode;
  while (block.parentNode !== editor) block = block.parentNode;
  const before = document.createRange();
  before.selectNodeContents(block);
  before.setEnd(selection.anchorNode, selection.anchorOffset);
  return { index: [...editor.childNodes].indexOf(block), offset: before.toString().length };
}

function putCaret({ index, offset }) {
  const block = editor.childNodes[index];
  if (!block) return;
  const walker = document.createTreeWalker(block, NodeFilter.SHOW_TEXT);
  let node;
  while ((node = walker.nextNode())) {
    if (offset <= node.length) return getSelection().collapse(node, offset);
    offset -= node.length;
  }
}

function command(name, value) {
  restore();
  const spot = name === "formatBlock" || name.endsWith("List") ? caretSpot() : null;
  document.execCommand(name, false, value);
  if (spot && spot.offset) putCaret(spot);
  keep();
}

for (const item of document.querySelectorAll("[data-block]")) item.onclick = () => command("formatBlock", item.dataset.block);
for (const item of document.querySelectorAll("[data-do]")) item.onclick = () => command(item.dataset.do);
$("link").onmousedown = (event) => event.preventDefault();
$("link").onclick = () => {
  $("linkbar").hidden = !$("linkbar").hidden;
  if (!$("linkbar").hidden) $("linkurl").focus();
};
$("addlink").onclick = () => {
  const url = $("linkurl").value.trim();
  if (!url.startsWith("https://") || /[\\s)]/.test(url)) return say("Links start with https://");
  $("linkbar").hidden = true;
  $("linkurl").value = "";
  restore();
  if (getSelection().isCollapsed) document.execCommand("insertHTML", false, el("a", { href: url, textContent: new URL(url).hostname }).outerHTML);
  else document.execCommand("createLink", false, url);
  keep();
};
$("divider").onclick = () => { place(el("hr")); keep(); };
$("picture").onclick = () => $("file").click();
$("file").onchange = async () => {
  const files = [...$("file").files];
  $("file").value = "";
  await addPictures(files);
};
// Pasted and dropped content comes in as plain text or pictures, never as someone else's formatting.
editor.onpaste = (event) => {
  event.preventDefault();
  const files = [...event.clipboardData.files];
  if (files.length) addPictures(files);
  else document.execCommand("insertText", false, event.clipboardData.getData("text/plain"));
};
editor.ondragover = (event) => event.preventDefault();
editor.ondrop = (event) => {
  event.preventDefault();
  const spot = document.caretRangeFromPoint && document.caretRangeFromPoint(event.clientX, event.clientY);
  if (spot) range = spot;
  addPictures([...event.dataTransfer.files]);
};
editor.oninput = keep;
$("title").oninput = keep;

function clearEditor() {
  editing = null;
  $("title").value = "";
  tags = [];
  showTags();
  fill("");
  range = null;
  localStorage.removeItem("draft");
  $("publish").textContent = "Publish";
}

async function open(id) {
  const post = await api("GET", "/posts/" + id);
  const { html } = await api("POST", "/preview", { body: post.body });
  editing = id;
  tags = post.appIds;
  showTags();
  $("title").value = post.title;
  fill(html);
  $("publish").textContent = "Save changes";
  scrollTo(0, 0);
}

async function restoreDraft() {
  const draft = JSON.parse(localStorage.getItem("draft") || "null");
  const wanted = Number(query.get("edit")) || null;
  if (draft && draft.user === user && (draft.title || draft.body) && (!wanted || draft.editing === wanted)) {
    const { html } = await api("POST", "/preview", { body: draft.body });
    editing = draft.editing;
    // A draft saved before tags were kept takes them from the post, so saving does not drop them.
    tags = draft.tags || (editing ? (await api("GET", "/posts/" + editing)).appIds : []);
    showTags();
    $("title").value = draft.title;
    fill(html);
    if (editing) $("publish").textContent = "Save changes";
  } else if (wanted) await open(wanted);
  else fill("");
}

// ---- account, profile and lists ----

function button(label, work) {
  return el("button", { textContent: label, onclick: run(work) });
}

const card = (title, detail, buttons) =>
  el("div", { className: "card" }, el("strong", { textContent: title }), el("div", { className: "muted", textContent: detail }), el("div", { className: "row" }, ...buttons));

function showAvatar() {
  $("avatar").hidden = !avatar;
  if (avatar) $("avatar").src = avatar;
}

async function refresh(first) {
  const me = token ? await api("GET", "/me") : null;
  user = me ? me.username : "";
  $("signin").hidden = !!me;
  $("writing").hidden = !me;
  $("extras").hidden = !me || inApp;
  $("top").hidden = inApp;
  $("signout").hidden = !me;
  $("who").textContent = user;
  if (!me) return;
  if (first) {
    $("name").value = me.displayName;
    $("bio").value = me.bio;
    $("website").value = me.link;
    avatar = me.avatar;
    showAvatar();
    await loadApps();
    await restoreDraft();
  }
  if (inApp) return;
  const status = { approved: "Published", rejected: "Not accepted", pending: "Waiting for review" };
  $("mine").hidden = me.posts.length === 0;
  $("posts").replaceChildren(...me.posts.map((post) => {
    const buttons = [
      button("Edit", () => open(post.id)),
      button("Delete", async () => {
        if (!confirm("Delete this post for good?")) return;
        await api("DELETE", "/posts/" + post.id);
        if (editing === post.id) clearEditor();
        await refresh();
      }),
    ];
    if (post.status === "approved") buttons.push(button("View", async () => { location.href = "/p/" + post.id; }));
    return card(post.title, status[post.status], buttons);
  }));
  const waiting = me.trusted ? (await api("GET", "/review/posts")).posts : [];
  $("review").hidden = waiting.length === 0;
  $("waiting").replaceChildren(...waiting.map((post) => {
    const decide = (action) => async () => { await api("POST", "/review/posts/" + post.id, { action }); await refresh(); };
    return card(post.title, "by " + post.authorName, [
      button("Read", async () => { location.href = "/write?edit=" + post.id; }),
      button("Publish", decide("approve")),
      button("Reject", decide("reject")),
    ]);
  }));
}

const signIn = (path) => run(async () => {
  const data = await api("POST", path, { username: $("username").value, password: $("password").value });
  token = data.token;
  localStorage.setItem("token", token);
  $("password").value = "";
  if (data.recoveryKey) {
    $("keytext").textContent = data.recoveryKey;
    $("key").hidden = false;
  }
  await refresh(true);
});
$("login").onclick = signIn("/auth/login");
$("register").onclick = signIn("/auth/register");
$("keydone").onclick = () => { $("key").hidden = true; $("keytext").textContent = ""; };
$("signout").onclick = run(async () => { await api("POST", "/auth/logout"); clearEditor(); signOut(); });
$("clear").onclick = () => {
  if ($("clear").textContent === "Start over") {
    $("clear").textContent = "Press again to clear everything";
    setTimeout(() => { $("clear").textContent = "Start over"; }, 3000);
    return;
  }
  $("clear").textContent = "Start over";
  clearEditor();
  say("");
};
$("avatarpick").onclick = () => $("avatarfile").click();
$("avatarfile").onchange = run(async () => {
  const file = $("avatarfile").files[0];
  $("avatarfile").value = "";
  if (!file) return;
  say("Uploading...");
  const picture = await shrink(file, 400);
  avatar = (await api("POST", "/images", picture, picture.type)).url;
  showAvatar();
  say("Press Save profile to keep it.");
});
$("saveprofile").onclick = run(async () => {
  await api("PUT", "/me", { displayName: $("name").value, bio: $("bio").value, link: $("website").value, avatar });
  say("Profile saved.");
});
$("publish").onclick = run(async () => {
  if (document.querySelector("figure.sending")) throw new Error("Wait for the pictures to finish uploading");
  const post = { title: $("title").value, body: markup(), appIds: tags };
  $("publish").disabled = true;
  try {
    const result = editing ? await api("PUT", "/posts/" + editing, post) : await api("POST", "/posts", post);
    clearEditor();
    if (inApp) { location.href = "handset://" + (result.status === "approved" ? "published" : "sent"); return; }
    await refresh();
    say(result.status === "approved" ? "Published." : "Sent. It shows up once it has been checked.");
  } finally {
    $("publish").disabled = false;
  }
});

document.execCommand("defaultParagraphSeparator", false, "p");
document.execCommand("styleWithCSS", false, false);
run(() => refresh(true))();
`;

export const writePage = () => page("Write a post", body, script);
