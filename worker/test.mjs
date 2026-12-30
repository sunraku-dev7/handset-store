// Runs the Worker against an in-memory SQLite database: `node worker/test.mjs`.
import { RENAMED } from "./src/renamed.js";
import assert from "node:assert/strict";
import { generateKeyPairSync, verify } from "node:crypto";
import { localDb } from "./local-db.mjs";
import worker from "./src/index.js";
import oldFeedback from "./src/old-feedback.js";
import { renderMarkup } from "./src/markup.js";
import { remember, forget } from "./src/cache.js";
import { toDer } from "./src/news.js";
import { tursoDb, resolveDb } from "./src/db.js";

const KEY = "test-owner-key-123456";
// No published list yet, so nothing here asks the real one.
const env = { DB: localDb(), ADMIN_TOKEN: "test-owner-key-123456", RATE_SALT: "salt", DATA_URL: "http://127.0.0.1:9/" };

async function call(method, path, body, token, ip = "198.51.100.1", extra = {}) {
  const headers = { "cf-connecting-ip": ip, ...extra };
  if (token) headers.authorization = `Bearer ${token}`;
  const response = await worker.fetch(
    new Request(`https://api.test${path}`, { method, headers, body: body && JSON.stringify(body) }),
    env,
  );
  const raw = await response.text();
  const isJson = response.headers.get("content-type").startsWith("application/json");
  return { status: response.status, data: isJson ? JSON.parse(raw) : raw };
}

const password = "correct horse battery";
const signup = await call("POST", "/auth/register", { username: "Tester", password });
assert.equal(signup.status, 201);
assert.match(signup.data.recoveryKey, /^([A-Z2-9]{5}-){3}[A-Z2-9]{5}$/);
assert.equal((await call("POST", "/auth/register", { username: "tester", password })).status, 409);
assert.equal((await call("POST", "/auth/login", { username: "tester", password: "wrong password" })).status, 401);
let token = (await call("POST", "/auth/login", { username: "tester", password })).data.token;
assert.ok(token);
assert.equal((await call("GET", "/me")).status, 401);

const submission = { name: "Example", url: "https://github.com/example/app", category: "utility" };
assert.equal((await call("POST", "/submissions", submission, null, "198.51.100.9")).status, 201, "no account needed");
assert.equal((await call("POST", "/posts", { title: "Guide", body: "x".repeat(60) })).status, 401);
assert.equal((await call("POST", "/submissions", { ...submission, url: "https://evil.example/a" }, token)).status, 400);
assert.equal((await call("POST", "/submissions", submission, token)).status, 409, "one request per project");
assert.equal(
  (await call("POST", "/submissions", { ...submission, url: "https://github.com/Example/App.git/" }, token)).status,
  409,
);
assert.equal(
  (await call("POST", "/submissions", { ...submission, url: "https://codeberg.org/example/other" }, token)).status,
  201,
);
await call("POST", "/admin/action", { action: "request.reject", id: 2 }, KEY);
assert.equal((await call("POST", "/posts", { title: "Guide", body: "x".repeat(60) }, token)).status, 201);
assert.equal((await call("GET", "/posts")).data.posts.length, 0, "pending posts stay hidden");
assert.equal((await call("GET", "/admin/data", null, "wrong")).status, 401);
const queue = (await call("GET", "/admin/data", null, KEY)).data;
assert.equal(queue.posts.length, 1);
await call("POST", "/admin/action", { action: "post.approve", id: queue.posts[0].id }, KEY);
assert.equal((await call("GET", "/posts")).data.posts[0].author, "tester");

const bad = { title: "T", items: [{ title: "x", url: "javascript:alert(1)" }] };
assert.equal((await call("POST", "/cards", bad, token)).status, 400);
const card = await call(
  "POST",
  "/cards",
  { title: "<b>Top</b>", items: [{ title: "Site", url: "https://example.org/a" }] },
  token,
);
assert.equal((await call("GET", `/cards/${card.data.id}`)).data.items[0].url, "https://example.org/a");
assert.ok((await call("GET", `/c/${card.data.id}`)).data.includes("&lt;b&gt;Top&lt;/b&gt;"));

await call("PUT", "/votes/auxio", { vote: true }, token);
assert.equal((await call("PUT", "/votes/auxio", { vote: true }, token)).data.total, 1, "one vote per account");
assert.equal((await call("GET", "/votes")).data.auxio, 1);
assert.equal((await call("PUT", "/votes/auxio", { vote: false }, token)).data.total, 0);
// An app that got a new id in 2.0.4 is one app to phones before and after it.
const [firstId, newId] = Object.entries(RENAMED)[0];
await call("PUT", "/votes/" + firstId, { vote: true }, token);
assert.equal((await call("PUT", "/votes/" + newId, { vote: true }, token)).data.total, 1, "old and new id share a vote");
const bothTotals = (await call("GET", "/votes")).data;
assert.deepEqual([bothTotals[firstId], bothTotals[newId]], [1, 1]);
assert.deepEqual((await call("GET", "/me", undefined, token)).data.votes?.toSorted(), [firstId, newId].toSorted());
assert.equal((await call("PUT", "/votes/" + firstId, { vote: false }, token)).data.total, 0);

const me = (await call("GET", "/me", null, token)).data;
assert.equal(me.submissions[0].status, "rejected");

const recovered = await call("POST", "/auth/recover", {
  username: "tester",
  recoveryKey: signup.data.recoveryKey.toLowerCase(),
  newPassword: "a different password",
});
assert.equal(recovered.status, 200);
assert.equal((await call("GET", "/me", null, token)).status, 401, "old sessions end on recovery");
assert.notEqual(recovered.data.recoveryKey, signup.data.recoveryKey);

// One phone runs out; another on the same mobile network does not.
const say = (id) => call("POST", "/feedback", { message: "hi" }, null, "203.0.113.9", { "x-device-id": id });
for (let i = 0; i < 10; i++) assert.equal((await say("device-aaaaaaaaaaaaaaa1")).status, 201);
assert.equal((await say("device-aaaaaaaaaaaaaaa1")).status, 429);
assert.equal((await say("device-aaaaaaaaaaaaaaa2")).status, 201);

// Requests: everyone can see and vote without an account.
const phone = (n) => ({ "x-device-id": `device-000000000000${n}` });
const listed = (await call("GET", "/requests", null, null, "198.51.100.1", phone(1))).data.requests;
assert.equal(listed.length, 1);
assert.equal(listed[0].note, undefined, "notes for the reviewer stay private");
const rid = listed[0].id;
const voteAs = (n, up = true) => call("POST", `/requests/${rid}/vote`, { vote: up }, null, "198.51.100.1", phone(n));
await voteAs(1);
assert.equal((await voteAs(1)).data.votes, 1, "one vote per phone");
assert.equal((await voteAs(2)).data.votes, 2);
assert.equal((await voteAs(2, false)).data.votes, 1);
assert.equal((await call("POST", `/requests/${rid}/vote`, { vote: true })).status, 400, "needs a device id");
assert.equal((await call("GET", "/requests", null, null, "198.51.100.1", phone(1))).data.requests[0].voted, true);
for (const n of [1, 2, 3]) await call("POST", `/requests/${rid}/report`, {}, null, "198.51.100.1", phone(n));
assert.equal((await call("GET", "/requests")).data.requests.length, 1, "made-up phone ids on one network cannot hide it");
for (const n of [2, 3]) await call("POST", `/requests/${rid}/report`, {}, null, `198.51.100.${n}`, phone(n));
assert.equal((await call("GET", "/requests")).data.requests.length, 0, "reported requests are hidden");
assert.equal((await call("GET", "/admin/data", null, KEY)).data.requests.find((r) => r.id === rid).reports, 3);
await call(
  "POST",
  "/submissions",
  { ...submission, url: "https://github.com/a/b", icon: "https://tracker.example/x.png", screenshots: ["https://raw.githubusercontent.com/a/b/1.png", "https://tracker.example/2.png"] },
  null,
  "198.51.100.7",
);
const clean = (await call("GET", "/requests")).data.requests[0];
assert.deepEqual([clean.icon, clean.screenshots], ["", ["https://raw.githubusercontent.com/a/b/1.png"]]);

// Blogs: a trusted writer publishes at once, others wait for them.
const signupAs = async (name) => (await call("POST", "/auth/register", { username: name, password }, null, "192.0.2.5")).data.token;
const owner = await signupAs("owner");
const writer = await signupAs("writer");
assert.equal((await call("POST", "/admin/action", { action: "user.trust", username: "owner" }, writer)).status, 401);
assert.equal((await call("POST", "/admin/action", { action: "user.trust", username: "owner" }, KEY)).status, 200);
const post = { title: "Hello", body: "A first post with enough words to pass the length check here." };
assert.equal((await call("POST", "/posts", post, owner)).data.status, "approved");
const waiting = (await call("POST", "/posts", post, writer)).data;
assert.equal(waiting.status, "pending");
assert.equal((await call("GET", `/posts/${waiting.id}`)).status, 401, "unpublished posts are private");
assert.equal((await call("GET", `/p/${waiting.id}`)).status, 404);
assert.equal((await call("GET", "/review/posts", null, writer)).status, 403);
assert.equal((await call("POST", `/review/posts/${waiting.id}`, { action: "approve" }, owner)).status, 200);
assert.equal((await call("GET", `/p/${waiting.id}`)).status, 200);
assert.equal((await call("PUT", `/posts/${waiting.id}`, post, writer)).data.status, "pending", "edits are checked again");
const stranger = await signupAs("stranger");
assert.equal((await call("PUT", `/posts/${waiting.id}`, post, stranger)).status, 404);
assert.equal((await call("DELETE", `/posts/${waiting.id}`, null, stranger)).status, 404);
assert.equal((await call("DELETE", `/posts/${waiting.id}`, null, writer)).status, 200);

// Pictures.
const upload = async (bytes, who) =>
  worker.fetch(
    new Request("https://api.test/images", { method: "POST", headers: { authorization: `Bearer ${who}` }, body: bytes }),
    env,
  );
const jpeg = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 4]);
assert.equal((await upload(jpeg, "nobody")).status, 401);
assert.equal((await upload(new TextEncoder().encode("<svg onload=alert(1)>"), writer)).status, 400);
assert.equal((await upload(new Uint8Array(901 * 1024), writer)).status, 413);
const stored = await (await upload(jpeg, writer)).json();
const served = await worker.fetch(new Request(stored.url), env);
assert.equal(served.headers.get("content-type"), "image/jpeg");
assert.deepEqual(new Uint8Array(await served.arrayBuffer()), jpeg);
const webp = new Uint8Array([0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50, 1]);
const small = await (await upload(webp, writer)).json();
assert.equal((await worker.fetch(new Request(small.url), env)).headers.get("content-type"), "image/webp");

// Markup never lets a post add its own HTML or script links.
const html = renderMarkup(
  `## Title\n<script>x</script>\n- **one**\n- [two](https://a.example/?q=1&r=2)\n![cat](${stored.url})\n[bad](javascript:alert(1))\n![x](https://a.example/"onerror="alert(1))`,
);
assert.ok(html.includes("<h2>Title</h2>") && html.includes("<li><strong>one</strong></li>"));
assert.ok(html.includes('href="https://a.example/?q=1&amp;r=2"') && html.includes(`<img src="${stored.url}" alt="cat"`));
assert.ok(!html.includes("<script>") && !html.includes('href="javascript') && !html.includes('"onerror='));
assert.ok((await call("GET", "/write")).data.includes("Drop or paste pictures"));

// Owner dashboard.
const act = (change, key = KEY, ip) => call("POST", "/admin/action", change, key, ip);
const data = async () => (await call("GET", "/admin/data", null, KEY)).data;
assert.equal((await act({ action: "request.delete", id: rid }, writer)).status, 401);
assert.equal((await act({ action: "nothing" })).status, 400);
const added = { action: "request.add", url: "https://github.com/Own/Tool", name: "Own Tool", category: "utility" };
assert.equal((await act(added)).status, 200);
assert.equal((await act(added)).status, 409);
const feed = (await call("GET", "/catalog/approved")).data.apps.find((app) => app.id === "own-tool");
assert.deepEqual([feed.source, feed.icon], [{ kind: "github", repo: "own/tool", asset_keyword: "" }, "https://github.com/own.png"]);
const wanted = (await data()).requests.find((r) => r.name === "Own Tool");
assert.equal((await act({ action: "request.block", id: wanted.id })).status, 200);
assert.equal((await call("POST", "/submissions", { url: added.url, name: "x", category: "utility" }, null, "203.0.113.20")).status, 409);
assert.ok(!(await call("GET", "/catalog/approved")).data.apps.some((app) => app.id === "own-tool"));
// Dated by approval, however long ago it was sent in.
await env.DB.prepare("UPDATE submissions SET created_at = 0 WHERE id = ?").bind(wanted.id).run();
await act({ action: "request.approve", id: wanted.id });
const dated = (await call("GET", "/catalog/approved")).data.apps.find((app) => app.id === "own-tool");
assert.equal(dated.added_at, new Date().toISOString().slice(0, 10));
await act({ action: "request.block", id: wanted.id });

assert.equal((await act({ action: "controls.save", blockedPackages: ["org.bad.app"], blockedAppIds: [] })).status, 200);
assert.deepEqual((await call("GET", "/controls.json")).data.blockedPackages, ["org.bad.app"]);
assert.equal((await act({ action: "prompts.save", prompts: [{ type: "poll", title: "Pick", options: ["a"] }] })).status, 400);
await act({ action: "prompts.save", prompts: [{ type: "poll", title: "Pick", options: ["a", "b"] }] });
assert.equal((await call("GET", "/prompts.json")).data.prompts[0].endpointUrl, "https://api.test/poll");

// Kept for seconds only: an open app shows a new message almost at once.
const promptFeed = await worker.fetch(new Request("https://api.test/prompts.json"), env);
assert.equal(promptFeed.headers.get("cache-control"), "public, max-age=5");

// One answer per phone, only for a running poll and one of its choices.
const poll = (await call("GET", "/prompts.json")).data.prompts[0];
assert.equal(poll.priority, "normal");
const answer = (choice, n) => call("POST", "/poll", { prompt_id: poll.id, choice }, null, "192.0.2.50", n ? phone(n) : {});
assert.equal((await answer("a")).status, 400, "a phone id is needed");
assert.equal((await answer("zzz", 1)).status, 400);
assert.equal((await answer("a", 1)).status, 201);
assert.equal((await answer("b", 1)).status, 409, "no second vote");
assert.equal((await answer("b", 2)).status, 201);
assert.deepEqual((await data()).tallies.map((row) => [row.choice, row.total]), [["a", 1], ["b", 1]]);
await act({ action: "prompts.save", prompts: [{ ...poll, expiresAt: "2020-01-01" }] });
assert.equal((await answer("a", 3)).status, 410, "ended");

const banned = (await data()).users.find((u) => u.username === "writer");
await act({ action: "user.ban", id: banned.id });
assert.equal((await call("GET", "/me", null, writer)).status, 401);
assert.equal((await call("POST", "/auth/login", { username: "writer", password }, null, "192.0.2.9")).status, 403);
await act({ action: "user.delete", id: banned.id });
assert.ok(!(await data()).users.some((u) => u.username === "writer"));
assert.equal((await data()).pictures.length, 0);

for (let i = 0; i < 10; i++) await act({ action: "nothing" }, "guess", "203.0.113.66");
assert.equal((await act({ action: "nothing" }, KEY, "203.0.113.66")).status, 429, "guessing locks the address out");
assert.ok((await call("GET", "/admin")).data.includes("Enter your owner key"));
// The old feedback address hands its messages to this server.
const oldAddress = (init) => oldFeedback.fetch(new Request("https://handset-feedback.test/", init), { API: { fetch: (request) => worker.fetch(request, env) } });
const sent = await oldAddress({ method: "POST", headers: { "content-type": "application/json", "cf-connecting-ip": "198.51.100.77" }, body: JSON.stringify({ message: "from an old address", app_version: "2.0.3" }) });
assert.equal(sent.status, 201);
assert.ok(JSON.stringify(await data()).includes("from an old address"));
assert.equal((await oldAddress({ method: "POST", body: "{}" })).status, 400);
assert.equal((await oldAddress({})).status, 200);

// The store list for hiding apps: owner only, and accepted apps are in it.
const realFetch = globalThis.fetch;
const shelfFiles = {
  "shelf/now.json": { hash: "0123456789abcdef99" },
  "shelf/all-0123456789abcdef.json": [{ id: "listed-app", name: "Listed", package: "org.listed.app", about: "Listed text", apk: "https://x.test/a.apk" }],
};
env.DATA_URL = "https://data.test/";
globalThis.fetch = async (url, init) => {
  if (!String(url).startsWith(env.DATA_URL)) return realFetch(url, init);
  const file = shelfFiles[String(url).slice(env.DATA_URL.length)];
  return new Response(JSON.stringify(file ?? null), { status: file ? 200 : 404 });
};
assert.equal((await call("GET", "/admin/apps")).status, 401);
const store = (await call("GET", "/admin/apps", null, KEY)).data.apps;
assert.equal(store.find((app) => app.id === "listed-app").package, "org.listed.app");
assert.ok(JSON.stringify((await call("GET", "/a/listed-app")).data).includes("Listed text"));
// Before the first shelf is published the old file still answers.
delete shelfFiles["shelf/now.json"];
shelfFiles["apps.json"] = [{ id: "old-app", name: "Old", packageName: "org.old.app" }];
assert.equal((await call("GET", "/admin/apps", null, KEY)).data.apps.find((app) => app.id === "old-app").package, "org.old.app");
shelfFiles["shelf/now.json"] = { hash: "0123456789abcdef99" };
assert.ok((await data()).posts.every((post) => typeof post.likes === "number"));

// An app the store lists cannot be asked for again, under its old name, its new one or on F-Droid. A fork can.
{
  const ask = async (name, url, packageName = "") =>
    (await call("POST", "/submissions", { name, url, packageName, category: "utility" }, null, "198.51.100.77")).status;
  const open = async () => (await call("GET", "/requests")).data.requests.map((r) => r.name);
  const list = [{ name: "Aegis", page: "https://github.com/Beem/Aegis", package: "com.beem.aegis" }];
  forget(env, "listed", "requests");
  shelfFiles["shelf/known.json"] = [];
  assert.equal(await ask("Early", "https://github.com/early/app", "org.early.app"), 201);
  assert.ok((await open()).includes("Early"));
  shelfFiles["shelf/known.json"] = [...list, { name: "Early", page: "https://github.com/early/app" }];
  forget(env, "listed", "requests");
  assert.ok(!(await open()).includes("Early"), "a request goes once its app is listed");
  assert.equal(await ask("Aegis", "https://github.com/beem/aegis/"), 409);
  assert.equal(await ask("Aegis", "https://github.com/beem/renamed", "com.beem.aegis"), 409);
  assert.equal(await ask("Aegis", "https://f-droid.org/packages/com.beem.aegis"), 409);
  assert.equal(await ask("Aegis fork", "https://github.com/other/aegis", "com.beem.aegis"), 201);
  assert.ok((await call("GET", "/requests")).data.requests.every((r) => !("package_name" in r)));
  delete shelfFiles["shelf/known.json"];
  forget(env, "listed", "requests");
}

// The write page offers the same store list to tag posts with.
assert.ok((await call("GET", "/apps")).data.apps.some((app) => app.id === "listed-app"));
new Function((await call("GET", "/write")).data.split("<script>")[1].split("</script>")[0]);

// The dashboard script must parse, and its picture lines must be picked out of a blog's text.
const script = (await call("GET", "/admin")).data.split("<script>")[1].split("</script>")[0];
new Function(script);
const picturePattern = new RegExp(script.match(/const picture = \/(.*)\/g;/)[1], "g");
assert.deepEqual([..."a ![cat](https://x.test/img/1) b".matchAll(picturePattern)].map((m) => m[2]), ["https://x.test/img/1"]);

// Profiles, and the fuller markup.
const poet = await signupAs("poet");
assert.equal((await call("PUT", "/me", { avatar: "https://tracker.example/x.png" }, poet)).status, 400);
const face = await (await upload(jpeg, poet)).json();
const about = { displayName: "A Poet", bio: "Writes.", link: "https://poet.example", avatar: face.url };
assert.equal((await call("PUT", "/me", about, poet)).status, 200);
assert.equal((await call("GET", "/me", null, poet)).data.displayName, "A Poet");
await act({ action: "user.trust", username: "poet" });
const verse = (await call("POST", "/posts", post, poet)).data;
assert.equal((await call("GET", `/posts/${verse.id}`)).data.authorName, "A Poet");
assert.ok((await call("GET", `/p/${verse.id}`)).data.includes("poet.example"));
const rich = renderMarkup(`### Small\n> said\n\n1. one\n2. two\n---\n*it* and **bold *both*** [**b**](https://a.example/*x*)\n![A cat](${face.url})`);
for (const part of ["<h3>Small</h3>", "<blockquote>said</blockquote>", "<ol><li>one</li><li>two</li></ol>", "<hr>", "<em>it</em>", "<strong>bold <em>both</em></strong>", 'href="https://a.example/*x*"', "<figcaption>A cat</figcaption>"]) {
  assert.ok(rich.includes(part), part + " in " + rich);
}

// Comments on a request need an account; the writer or the owner can remove them.
const asked = (await call("POST", "/submissions", { name: "Talk", url: "https://github.com/talk/app", category: "utility" }, null, "198.51.100.44")).status;
assert.equal(asked, 201);
const talk = (await call("GET", "/requests")).data.requests.find((item) => item.name === "Talk");
assert.equal((await call("POST", `/requests/${talk.id}/comments`, { body: "hi" })).status, 401);
assert.equal((await call("POST", `/requests/${talk.id}/comments`, { body: " " }, poet)).status, 400);
assert.equal((await call("POST", `/requests/${talk.id}/comments`, { body: "Works well" }, poet)).status, 201);
const said = (await call("GET", `/requests/${talk.id}/comments`)).data.comments;
assert.equal(said[0].authorName, "A Poet");
assert.equal((await call("GET", "/requests")).data.requests.find((item) => item.id === talk.id).comments, 1);
assert.equal((await call("GET", "/admin/data", null, KEY)).data.requests.find((item) => item.id === talk.id).comments.length, 1);
assert.equal((await call("DELETE", `/comments/${said[0].id}`)).status, 401);
assert.equal((await call("DELETE", `/comments/${said[0].id}`, null, poet)).status, 200);
// Once a request is turned down, what was said under it is no longer shown.
await call("POST", `/requests/${talk.id}/comments`, { body: "Old talk" }, poet);
await call("POST", "/admin/action", { action: "request.reject", id: talk.id }, KEY);
assert.equal((await call("GET", `/requests/${talk.id}/comments`)).data.comments.length, 0);

// Tags stay when a page that knows nothing about them saves the post.
const tagged = (await call("POST", "/posts", { ...post, appIds: ["one"] }, poet)).data;
await call("PUT", `/posts/${tagged.id}`, post, poet);
assert.deepEqual((await call("GET", `/posts/${tagged.id}`)).data.appIds, ["one"]);

// A signed-in vote belongs to the account. A vote made signed out moves to the account that signs in on that phone.
assert.equal((await call("POST", "/submissions", { name: "Two", url: "https://github.com/two/app", category: "utility" }, null, "198.51.100.45")).status, 201);
const handset = { "x-device-id": "0f0f0f0f-aaaa-bbbb-cccc-121212121212" };
const listAs = async (who) => {
  const reply = await call("GET", "/requests", null, who, "198.51.100.46", handset);
  assert.equal(reply.status, 200, JSON.stringify(reply.data));
  return reply.data.requests;
};
const find = async (who) => (await listAs(who)).find((item) => item.name === "Two");
const two = (await find()).id;
const like = (who, up = true) => call("POST", `/requests/${two}/vote`, { vote: up }, who, "198.51.100.46", handset);
const other = await signupAs("second");
assert.equal((await like()).data.votes, 1);
assert.equal((await find(poet)).voted, false, "loading the list does not move votes");
assert.equal((await call("POST", "/auth/login", { username: "poet", password }, null, "198.51.100.46", handset)).status, 200);
assert.equal((await find(poet)).voted, true);
assert.equal((await find(poet)).votes, 1);
assert.equal((await find(other)).voted, false, "another account has not voted");
assert.equal((await like(other)).data.votes, 2);
assert.equal((await like(other, false)).data.votes, 1);
assert.equal((await like("not-a-session")).status, 401);

// A reported request stays hidden on that phone only.
assert.equal((await call("POST", `/requests/${two}/report`, {}, null, "198.51.100.46", handset)).status, 201);
assert.equal(await find(other), undefined);
assert.ok((await call("GET", "/requests")).data.requests.some((item) => item.id === two));

// Two accounts on one network each have their own allowance for posts.
const home = "192.0.2.77";
const join = async (name) => (await call("POST", "/auth/register", { username: name, password }, null, home)).data.token;
const [one, another] = [await join("housemate_one"), await join("housemate_two")];
const writeAs = async (who) => (await call("POST", "/posts", post, who, home)).status;
for (let i = 0; i < 20; i++) assert.equal(await writeAs(one), 201);
assert.equal(await writeAs(one), 429);
assert.equal(await writeAs(another), 201);

// The owner's name and its look-alikes are closed to everyone else.
const newcomer = "192.0.2.90";
for (const taken of ["sunraku", "Sunraku1", "sun_raku_2", "5unr4ku", "xx_sunraku"]) {
  const reply = await call("POST", "/auth/register", { username: taken, password }, null, "192.0.2.91");
  assert.ok([409, 429].includes(reply.status), `${taken}: ${JSON.stringify(reply.data)}`);
}
const joiner = (await call("POST", "/auth/register", { username: "sunny", password }, null, newcomer)).data.token;
const rename = async (displayName) => (await call("PUT", "/me", { displayName, bio: "", link: "", avatar: "" }, joiner, newcomer)).status;
assert.equal(await rename("Sun Raku 2"), 400);
assert.equal(await rename("\u0455unraku"), 400);
assert.equal(await rename("Sunny"), 200);

// Only the sender can take a request back, and only before it is decided.
const sender = { "x-device-id": "1a1a1a1a-aaaa-bbbb-cccc-343434343434" };
const passerby = { "x-device-id": "2b2b2b2b-aaaa-bbbb-cccc-565656565656" };
const from = "198.51.100.77";
const send = async (name, url) => (await call("POST", "/submissions", { name, url, category: "utility" }, null, from, sender)).status;
assert.equal(await send("Kite", "https://github.com/kite/app"), 201);
assert.equal(await send("Reef", "https://github.com/reef/app"), 201);
const seen = async (who) => (await call("GET", "/requests", null, null, from, who)).data.requests;
const kite = (await seen(sender)).find((item) => item.name === "Kite");
const reef = (await seen(sender)).find((item) => item.name === "Reef");
assert.equal(kite.mine, true);
assert.equal((await seen(passerby)).find((item) => item.id === kite.id).mine, false);
assert.equal((await call("DELETE", `/requests/${kite.id}`, null, null, from, passerby)).status, 403);
assert.equal((await call("DELETE", `/requests/${kite.id}`, null, null, from)).status, 403);
assert.equal((await call("DELETE", `/requests/${kite.id}`, null, null, from, sender)).status, 200);
assert.equal((await seen(sender)).some((item) => item.id === kite.id), false);

await call("POST", `/requests/${reef.id}/vote`, { vote: true }, null, from, passerby);
await call("POST", "/admin/action", { action: "request.approve", id: reef.id }, KEY);
assert.equal((await call("DELETE", `/requests/${reef.id}`, null, null, from, sender)).status, 404, "already decided");
const mineOf = async (who) => (await call("GET", "/mine", null, null, from, who)).data;
assert.deepEqual((await mineOf(sender)).submitted.map((item) => [item.name, item.status]), [["Reef", "approved"]]);
assert.deepEqual((await mineOf(passerby)).voted.map((item) => [item.name, item.status]), [["Reef", "approved"]]);
assert.deepEqual((await mineOf(passerby)).submitted, []);
// Signing in on the phone that sent it keeps it theirs.
const claim = (await call("POST", "/auth/register", { username: "claimer", password }, null, from, sender)).data.token;
assert.equal((await call("GET", "/mine", null, claim, from)).data.submitted.length, 1);

// An announcement keeps the day it was first saved.
const announce = async (list) => (await call("POST", "/admin/action", { action: "prompts.save", prompts: list }, KEY)).status;
assert.equal(await announce([{ id: "hello", title: "Hello" }]), 200);
const first = (await call("GET", "/prompts.json")).data.prompts[0].createdAt;
assert.match(first, /^\d{4}-\d{2}-\d{2}$/);
assert.equal(await announce([{ id: "hello", title: "Hello again" }]), 200);
assert.equal((await call("GET", "/prompts.json")).data.prompts[0].createdAt, first);
assert.equal(await announce([{ id: "hello", title: "Hello", priority: "important" }, { id: "odd", title: "Odd", priority: "blocking" }]), 200);
assert.deepEqual((await call("GET", "/prompts.json")).data.prompts.map((prompt) => prompt.priority), ["important", "normal"]);

// Devs messages: a private talk that needs no account, and follows the phone's owner into one.
const chatPhone = (n) => ({ "x-device-id": `device-chat-00000000000${n}` });
const heard = async (headers, by) => (await call("GET", "/messages", null, by, "198.51.100.61", headers)).data.messages;
const tell = (said, headers, by) => call("POST", "/messages", { body: "Hi", ...said }, by, "198.51.100.61", headers);
const ownerDoes = (change) => call("POST", "/admin/action", change, KEY);
const chatsNow = async () => (await call("GET", "/admin/data", null, KEY)).data.chats;
await ownerDoes({ action: "prompts.save", prompts: [{ id: "news", title: "New look" }] });
const sentAt = (await call("GET", "/prompts.json")).data.prompts[0].sentAt;
assert.ok(sentAt > 0);
assert.equal((await tell({}, {})).status, 400, "needs a device id");
assert.equal((await tell({ body: " " }, chatPhone(1))).status, 400);
assert.equal((await tell({ body: "I like it", about: "news", phone: "2.0.4" }, chatPhone(1))).status, 201);
assert.equal((await tell({ about: "gone" }, chatPhone(2))).status, 201);
assert.deepEqual((await heard(chatPhone(1))).map((m) => [m.mine, m.body, m.about]), [[true, "I like it", "New look"]]);
assert.equal((await heard(chatPhone(3))).length, 0, "nobody sees someone else's talk");
const thread = (await chatsNow())[0];
assert.deepEqual([thread.phone, thread.seen, thread.username], ["2.0.4", 0, null]);
assert.equal((await call("GET", "/admin/chats")).status, 401);
assert.equal((await call("GET", `/admin/chats?after=${thread.id}`, null, KEY)).data.chats.length, 1);
assert.equal((await call("GET", "/prompts.json")).data.chatAt, 0);
assert.equal((await ownerDoes({ action: "chat.send", to: "made up", body: "Hello" })).status, 404);
assert.equal((await ownerDoes({ action: "chat.send", username: "nobody_here", body: "Hello" })).status, 404);
assert.equal((await ownerDoes({ action: "chat.send", to: thread.voter, body: "Thanks!" })).status, 200);
assert.ok((await call("GET", "/prompts.json")).data.chatAt > 0, "open phones are told to look");
assert.deepEqual((await heard(chatPhone(1))).map((m) => m.body), ["I like it", "Thanks!"]);
assert.equal((await heard(chatPhone(2))).length, 1);
await ownerDoes({ action: "chat.seen", to: thread.voter, id: thread.id });
assert.deepEqual((await chatsNow()).map((m) => m.seen), [1, 0, 1]);
const chatter = (await call("POST", "/auth/register", { username: "chatter", password }, null, "198.51.100.62", chatPhone(1))).data.token;
assert.equal((await heard(chatPhone(9), chatter)).length, 2, "signing in keeps the talk");
assert.equal((await heard(chatPhone(1))).length, 0);
await ownerDoes({ action: "chat.send", username: "chatter", body: "One more" });
assert.equal((await heard({}, chatter)).at(-1).body, "One more");
await ownerDoes({ action: "chat.delete", to: (await chatsNow()).find((m) => !m.username).voter });
assert.equal((await chatsNow()).length, 3, "only that person's talk goes");
await ownerDoes({ action: "user.delete", id: Number((await chatsNow()).find((m) => m.username).voter.slice(5)) });
assert.equal((await chatsNow()).length, 0, "a deleted account takes its talk along");
for (let i = 0; i < 30; i++) await tell({}, chatPhone(4));
assert.equal((await tell({}, chatPhone(4))).status, 429);

// Likes: one each, with or without an account, and they go when the post does.
const author = (await call("POST", "/auth/register", { username: "likewriter", password }, null, "198.51.100.89")).data.token;
await call("POST", "/admin/action", { action: "user.trust", username: "likewriter" }, KEY);
const liked = (await call("POST", "/posts", post, author)).data;
assert.equal(liked.status, "approved", JSON.stringify(liked));
const reader = { "x-device-id": "3c3c3c3c-aaaa-bbbb-cccc-787878787878" };
const at = "198.51.100.88";
const likeAs = (who, device, like = true) => call("POST", `/posts/${liked.id}/like`, { like }, who, at, device);
const read = async (who, device) => (await call("GET", "/posts", null, who, at, device)).data.posts.find((p) => p.id === liked.id);
assert.equal((await likeAs(null, {})).status, 400, "needs a phone or an account");
assert.equal((await likeAs(null, reader)).data.likes, 1);
assert.equal((await likeAs(null, reader)).data.likes, 1, "one each");
assert.equal((await read(null, reader)).liked, true);
assert.equal((await read(null, {})).liked, false);
const fan = (await call("POST", "/auth/register", { username: "fan", password }, null, at, reader)).data.token;
assert.equal((await read(fan, {})).liked, true, "the phone's like moved to the account");
assert.equal((await likeAs(fan, reader, false)).data.likes, 0);
await likeAs(fan, reader);
await call("DELETE", `/posts/${liked.id}`, null, author);
assert.equal((await likeAs(fan, reader)).status, 404);
assert.equal((await env.DB.prepare("SELECT COUNT(*) AS n FROM post_likes WHERE post_id = ?").bind(liked.id).first()).n, 0);

// Broken app reports: saved without an account, listed for the owner, cleared per app.
const broken = { prompt_id: "vlc", message: "Won't install", app_version: "1", device_model: "Test", android_sdk: 36 };
assert.equal((await call("POST", "/reports", broken, null, "198.51.100.120")).status, 201);
const reports = async () => (await call("GET", "/admin/data", null, KEY)).data.messages.filter((m) => m.kind === "broken");
assert.deepEqual((await reports()).map((m) => [m.prompt_id, m.message]), [["vlc", "Won't install"]]);
assert.equal((await call("POST", "/admin/action", { action: "broken.clear", id: "vlc" }, KEY)).status, 200);
assert.equal((await reports()).length, 0);

// The reserved name is made and re-passworded only with the owner key.
const mine = { action: "owner.account", password: "owner-pass-1" };
const signIn = (pass) => call("POST", "/auth/login", { username: "sunraku", password: pass }, null, "198.51.100.130");
assert.equal((await call("POST", "/admin/action", mine, fan)).status, 401);
assert.equal((await call("POST", "/admin/action", mine, KEY)).status, 200);
const session = (await signIn("owner-pass-1")).data.token;
assert.equal((await call("GET", "/me", null, session)).data.trusted, true);
assert.equal((await call("POST", "/admin/action", { ...mine, password: "owner-pass-2" }, KEY)).status, 200);
assert.equal((await call("GET", "/me", null, session)).status, 401);
assert.equal((await signIn("owner-pass-1")).status, 401);
assert.equal((await signIn("owner-pass-2")).status, 200);

// Refused sign-ups do not count against the hour's allowance.
const signUp = (name) => call("POST", "/auth/register", { username: name, password }, null, "198.51.100.131");
for (let i = 0; i < 8; i++) assert.equal((await signUp("sunraku")).status, 409);
assert.equal((await signUp("latecomer")).status, 201);

// F-Droid and GitLab subgroup apps carry screenshots, author, and package through approval.
const fdroidAdded = {
  action: "request.add",
  url: "https://f-droid.org/en/packages/org.example.books/",
  name: "Books",
  category: "reading",
  screenshots: "https://f-droid.org/repo/org.example.books/en-US/phoneScreenshots/1.jpg\nhttps://evil.example/bad.jpg",
};
assert.equal((await call("POST", "/admin/action", fdroidAdded, KEY)).status, 200);
const fdroidApproved = (await call("GET", "/catalog/approved")).data.apps.find((a) => a.id === "books");
assert.equal(fdroidApproved.package, "org.example.books");
assert.equal(fdroidApproved.author, "F-Droid");
assert.deepEqual(fdroidApproved.screenshots, ["https://f-droid.org/repo/org.example.books/en-US/phoneScreenshots/1.jpg"]);
const addedSub = await call(
  "POST",
  "/submissions",
  { name: "SubApp", url: "https://gitlab.com/group/sub/app/-/releases", category: "utility" },
  null,
  "198.51.100.135",
);
assert.equal(addedSub.status, 201);
new Function((await call("GET", "/admin")).data.split("<script>")[1].split("</script>")[0]);

// Accepting an app with no pictures looks them up.
globalThis.fetch = async (url) =>
  String(url).endsWith("/README.md")
    ? new Response("## Screenshots\n![one](shots/one.png)")
    : new Response("", { status: 404 });
const bare = { name: "Bare", url: "https://github.com/example/bare", category: "utility" };
assert.equal((await call("POST", "/submissions", bare, null, "198.51.100.136")).status, 201);
const bareId = (await call("GET", "/requests")).data.requests.find((r) => r.name === "Bare").id;
assert.equal((await call("POST", "/admin/action", { action: "request.approve", id: bareId }, KEY)).status, 200);
assert.deepEqual((await call("GET", "/catalog/approved")).data.apps.find((a) => a.id === "bare").screenshots, [
  "https://raw.githubusercontent.com/example/bare/HEAD/shots/one.png",
]);

// A GitLab project inside subgroups keeps its whole path.
const nested = { name: "Nested", url: "https://gitlab.com/group/deep/tool", category: "utility" };
assert.equal((await call("POST", "/submissions", nested, null, "198.51.100.137")).status, 201);
assert.ok((await call("GET", "/requests")).data.requests.some((r) => r.url === "https://gitlab.com/group/deep/tool"));

// An English picture wins over its translations; one with no English copy stays.
globalThis.fetch = async (url) =>
  String(url).includes("/git/trees/")
    ? new Response(JSON.stringify({ tree: ["a-en", "a-zh", "b-zh-cn", "b-en", "c-de"].map((n) => ({ path: `docs/img/${n}.webp` })) }))
    : new Response("", { status: 404 });
const lang = await call("POST", "/admin/action", { action: "request.preview", url: "https://github.com/example/lang" }, KEY);
assert.deepEqual(lang.data.preview.screenshots.map((u) => u.split("/").pop()), ["a-en.webp", "b-en.webp", "c-de.webp"]);

// A logo named after the project stands in for a launcher icon that is only a vector.
globalThis.fetch = async (url) =>
  String(url).includes("/git/trees/")
    ? new Response(JSON.stringify({ tree: [{ path: "docs/logo.png" }, { path: "assets/robo-logo.svg" }] }))
    : new Response("", { status: 404 });
const logo = await call("POST", "/admin/action", { action: "request.preview", url: "https://github.com/example/robo" }, KEY);
assert.equal(logo.data.preview.icon, "https://raw.githubusercontent.com/example/robo/HEAD/assets/robo-logo.svg");

// A shared app link shows a page that leads into the store.
globalThis.fetch = async () =>
  new Response(JSON.stringify([{ id: "notes", name: "Notes <b>", description: "Write things", githubRepo: "example/notes" }]));
const shared = await call("GET", "/a/notes");
assert.equal(shared.status, 200);
assert.ok(shared.data.includes("handset://app/notes") && shared.data.includes('href="/get"'));
assert.ok(!shared.data.includes("github.com/"), "a shared page does not send people to the repository");
assert.ok(shared.data.includes("Notes &lt;b&gt;"), "names are escaped");
assert.equal((await call("GET", "/a/nothing")).status, 404);
globalThis.fetch = async (url) =>
  new Response(JSON.stringify(url.includes("shizuku") ? [{ name: "Tool", repo: "Someone/Tool", summary: "Does things" }] : []));
assert.ok((await call("GET", "/a/sz-someone-tool")).data.includes("handset://app/sz-someone-tool"), "Shizuku apps have pages too");

// Release info is fetched once, kept, and served again when GitHub refuses.
let githubCalls = 0;
globalThis.fetch = async () => {
  githubCalls++;
  return new Response(JSON.stringify({ tag_name: "v1", secret: 1, assets: [{ name: "a.apk", size: 3, browser_download_url: "https://x/a.apk", uploader: {} }] }));
};
const release = await call("GET", "/gh/Example/Notes/releases/latest");
assert.equal(release.data.tag_name, "v1");
assert.ok(!("secret" in release.data) && !("uploader" in release.data.assets[0]));
assert.equal((await call("GET", "/gh/example/notes/releases/latest")).data.tag_name, "v1");
assert.equal(githubCalls, 1, "served from the copy");
env.DB.prepare("UPDATE github_cache SET fetched_at = ?").bind(Date.now() - 60 * 60 * 1000).run();
globalThis.fetch = async () => new Response("limited", { status: 403 });
await new Promise((done) => setTimeout(done, 10));
assert.equal((await call("GET", "/gh/example/notes/releases/latest")).data.tag_name, "v1", "an old copy beats nothing");
assert.equal((await call("GET", "/gh/example/other/releases")).status, 502);
assert.equal((await call("GET", "/gh/example/../releases")).status, 404);

// Without the API, GitHub's ordinary pages still give the download links.
const asset = (tag) => `<li><a href="/a/b/releases/download/${tag}/app.apk">app.apk</a><span>3.5 MB</span></li>`;
globalThis.fetch = async (url) => {
  if (url.startsWith("https://api.github.com/")) return new Response("limited", { status: 403 });
  if (url.endsWith("/releases/latest")) return new Response(null, { status: 302, headers: { location: "https://github.com/a/b/releases/tag/v1" } });
  if (url.endsWith(".atom")) {
    return new Response(["v2-beta", "v1"].map((tag) => `<entry><updated>2026-01-01</updated><link href="https://github.com/a/b/releases/tag/${tag}"/></entry>`).join(""));
  }
  return new Response(asset(url.split("/").pop()));
};
const scraped = await call("GET", "/gh/a/b/releases");
assert.deepEqual(scraped.data.map((item) => [item.tag_name, item.prerelease]), [["v2-beta", true], ["v1", false]]);
assert.equal(scraped.data[1].assets[0].browser_download_url, "https://github.com/a/b/releases/download/v1/app.apk");
assert.equal(scraped.data[1].assets[0].size, 3670016);

// Screenshots go up without an account, stay on the request, and strays are cleared.
const sendShot = async (headers) => {
  const reply = await worker.fetch(
    new Request("https://api.test/shots", { method: "POST", headers: { "cf-connecting-ip": "192.0.2.150", ...headers }, body: new Uint8Array([0xff, 0xd8, 0xff, 0x00]) }),
    env,
  );
  return { status: reply.status, data: await reply.json() };
};
assert.equal((await sendShot({})).status, 400, "a phone says which it is");
const snap = { "x-device-id": "device-shots-000000001" };
const kept = await sendShot(snap);
assert.equal(kept.status, 201);
const stray = (await sendShot(snap)).data.url;
const ownIcon = (await sendShot(snap)).data.url;
const withShot = { name: "Shots", url: "https://github.com/example/shots", category: "utility", screenshots: [kept.data.url, "https://api.test/img/nothing"], icon: ownIcon };
assert.equal((await call("POST", "/submissions", withShot, null, "192.0.2.151")).status, 201);
const shotRow = (await call("GET", "/requests")).data.requests.find((item) => item.name === "Shots");
assert.deepEqual(shotRow.screenshots, [kept.data.url]);
env.DB.prepare("UPDATE images SET created_at = 0 WHERE user_id = 0").run();
await new Promise((done) => setTimeout(done, 10));
await sendShot(snap);
const gone = async (url) => (await worker.fetch(new Request(url), env)).status;
assert.equal(await gone(kept.data.url), 200);
assert.equal(await gone(ownIcon), 200, "an uploaded icon stays with its request");
assert.equal(await gone(stray), 404);

// Empty device returns empty /mine cleanly, and cached /requests keeps per-device voted/mine isolation.
assert.deepEqual((await call("GET", "/mine")).data, { submitted: [], voted: [] });
await call("POST", `/requests/${shotRow.id}/vote`, { vote: true }, null, "198.51.100.1", phone(1));
const reqUserA = (await call("GET", "/requests", null, null, "198.51.100.1", phone(1))).data.requests.find((r) => r.id === shotRow.id);
const reqUserB = (await call("GET", "/requests", null, null, "198.51.100.1", phone(99))).data.requests.find((r) => r.id === shotRow.id);
assert.equal(reqUserA.voted, true);
assert.equal(reqUserB.voted, false);

// /gh keeps working cleanly even when D1 rejects queries (e.g. free-tier row limit).
const brokenDb = { prepare: () => { throw new Error("D1 row read limit"); } };
const brokenEnv = { ...env, DB: brokenDb };
globalThis.fetch = async () => new Response(JSON.stringify({ tag_name: "v9", assets: [] }));
const ghFallback = await worker.fetch(new Request("https://api.test/gh/example/resilient/releases/latest"), brokenEnv);
assert.equal(ghFallback.status, 200);
assert.equal((await ghFallback.json()).tag_name, "v9");

// Public caches serve stale entries if the database temporarily rejects queries, while forget() clears them.
const staleEnv = { DB: {} };
let shouldFail = false;
const readCached = () => remember(staleEnv, "k", 0, async () => {
  if (shouldFail) throw new Error("quota");
  return { ok: true };
}, { staleFallback: true });
assert.deepEqual(await readCached(), { ok: true });
shouldFail = true;
await new Promise((done) => setTimeout(done, 5));
assert.deepEqual(await readCached(), { ok: true });
forget(staleEnv, "k");
await assert.rejects(readCached, /quota/);

// Turso adapter normalizes libsql:// URLs, reuses its singleton per env, and round-trips large blobs + 64-bit ints.
const bigBytes = new Uint8Array(120_000).map((_, i) => i & 0xff);
let lastTursoReq = null;
globalThis.fetch = async (url, init) => {
  lastTursoReq = { url, body: JSON.parse(init.body) };
  const arg = lastTursoReq.body.requests[0].stmt.args;
  return new Response(JSON.stringify({
    results: [{
      type: "ok",
      response: {
        type: "execute",
        result: {
          cols: [{ name: "id" }, { name: "data" }, { name: "empty" }],
          rows: [[arg[0], arg[1], arg[2]]],
          affected_row_count: 1,
          last_insert_rowid: "42",
        },
      },
    }],
  }));
};
const tEnv1 = resolveDb({ TURSO_URL: "libsql://demo-org.turso.io/", TURSO_AUTH_TOKEN: "tok" });
const tEnv2 = resolveDb({ TURSO_URL: "https://demo-org.turso.io", TURSO_AUTH_TOKEN: "tok" });
assert.equal(tEnv1.DB, tEnv2.DB, "same Turso DB reuses cache key");
assert.equal(tursoDb("libsql://demo-org.turso.io", "tok"), tEnv1.DB);
const row = await tEnv1.DB.prepare("SELECT ? AS id, ? AS data, ? AS empty").bind(99, bigBytes, null).first();
assert.equal(lastTursoReq.url, "https://demo-org.turso.io/v2/pipeline");
assert.equal(row.id, 99);
assert.equal(row.empty, null);
assert.equal(row.data.length, bigBytes.length);
assert.equal(row.data[119_999], bigBytes[119_999]);

// Signed notices: published when something phones care about changes, readable with the public key only.
{
  const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const site = { ...env, DB: localDb(), SITE: "https://api.test", NEWS_REPO: "me/news", NEWS_TOKEN: "t", NEWS_WAIT_MS: 1 };
  site.NEWS_KEY = privateKey.export({ type: "pkcs8", format: "der" }).toString("base64");
  const pushed = [];
  let down = false;
  const realFetch = globalThis.fetch;
  globalThis.fetch = async (url, options) => {
    if (!String(url).startsWith("https://api.github.com/repos/me/news/git/")) return new Response("", { status: 404 });
    if (down) return new Response("", { status: 500 });
    const input = JSON.parse(options.body);
    if (Array.isArray(input.tree)) pushed.push(Object.fromEntries(input.tree.map((file) => [file.path, file.content])));
    if (input.message) assert.deepEqual([input.author.name, input.committer.name, input.parents], ["sunraku-dev7", "sunraku-dev7", []]);
    if (input.force) assert.equal(options.method, "PATCH");
    return Response.json({ sha: "abc" });
  };
  const open = (text, name) => {
    const { body, sig } = JSON.parse(text);
    assert.ok(verify("sha256", Buffer.from(body), publicKey, Buffer.from(sig, "base64")), "signed");
    const content = JSON.parse(body);
    assert.equal(content.file, name);
    return content;
  };
  const latest = (name) => open(pushed.at(-1)[`${name}.json`], name);
  const waiting = [];
  const ctx = { waitUntil: (job) => waiting.push(job) };
  const ask = async (method, path, input, headers = {}) => {
    const request = new Request(`https://api.test${path}`, {
      method,
      headers: { "cf-connecting-ip": "198.51.100.200", ...headers },
      body: input && JSON.stringify(input),
    });
    const response = await worker.fetch(request, site, ctx);
    await Promise.all(waiting.splice(0));
    return response.json();
  };
  const owner = (input) => ask("POST", "/admin/action", input, { authorization: `Bearer ${KEY}` });
  const tick = async () => {
    await worker.scheduled({}, site, ctx);
    await Promise.all(waiting.splice(0));
  };

  await owner({ action: "prompts.save", prompts: [{ id: "hi", title: "Hello" }, { type: "poll", title: "Pick", options: ["a", "b"] }] });
  assert.equal(pushed.length, 1);
  assert.equal(latest("news").prompts.prompts[0].title, "Hello");
  assert.equal(latest("news").prompts.prompts[1].endpointUrl, "https://api.test/poll");
  await tick();
  assert.equal(pushed.length, 1, "nothing new, nothing sent");

  const phone = { "x-device-id": "device-news-000000000001" };
  const sent = await ask("POST", "/submissions", { name: "Kite", url: "https://github.com/kite/app", category: "utility" }, phone);
  assert.deepEqual(latest("news").requests, [{ id: sent.id, name: "Kite" }]);
  const { stamps } = latest("news");
  assert.equal(stamps.community, latest("community").at);
  await ask("POST", `/requests/${sent.id}/vote`, { vote: true }, phone);
  assert.equal(pushed.length, 2, "votes wait for the timer");
  const quiet = latest("news").at;
  await tick();
  assert.equal(latest("community").requests[0].votes, 1);
  assert.ok(latest("community").at > stamps.community);
  assert.ok(latest("news").at > quiet, "the stamp moved");

  down = true;
  await owner({ action: "request.approve", id: sent.id });
  assert.equal(pushed.length, 3);
  down = false;
  await tick();
  assert.deepEqual(latest("news").listed, [{ id: sent.id, name: "Kite", url: "https://github.com/kite/app" }], "sent once GitHub is back");
  assert.equal(latest("approved").apps[0].name, "Kite");

  const { tag } = await ask("POST", "/messages", { body: "Hi" }, phone).then(() => ask("GET", "/messages", null, phone));
  assert.match(tag, /^[a-f0-9]{16}$/);
  await tick();
  assert.deepEqual(latest("news").prompts.chats, {}, "only an answer counts");
  const { voter } = await site.DB.prepare("SELECT voter FROM dev_messages").first();
  await owner({ action: "chat.send", to: voter, body: "A private answer" });
  assert.ok(latest("news").prompts.chats[tag] > 0);
  assert.ok(!JSON.stringify(pushed).includes("private answer") && !JSON.stringify(pushed).includes(voter), "nothing private goes out");

  const direct = await worker.fetch(new Request("https://api.test/news/news.json"), site);
  assert.equal(open(await direct.text(), "news").at, latest("news").at, "the server gives the same file");
  assert.equal((await worker.fetch(new Request("https://api.test/news/news.json"), env)).status, 404, "off without a key");
  // Someone else is publishing and never finishes.
  await site.DB.prepare("INSERT INTO settings (key, value) VALUES ('news_lock', ?)").bind(String(Date.now() + 60_000)).run();
  const count = pushed.length;
  await owner({ action: "controls.save", blockedAppIds: ["bad"], blockedPackages: [] });
  assert.equal(pushed.length, count);
  await site.DB.prepare("UPDATE settings SET value = '1' WHERE key = 'news_lock'").run();
  await tick();
  assert.ok(latest("news").controls.blockedAppIds.includes("bad"));
  // Halves that start with a zero or a high bit are where the conversion can go wrong.
  const halves = new Uint8Array(64);
  halves[31] = 5;
  halves[32] = 0x80;
  assert.equal(Buffer.from(toDer(halves)).toString("hex"), `302602010502210080${"00".repeat(31)}`);
  globalThis.fetch = realFetch;
}

console.log("worker tests ok");
