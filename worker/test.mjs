// Runs the Worker against an in-memory SQLite database: `node worker/test.mjs`.
import assert from "node:assert/strict";
import { localDb } from "./local-db.mjs";
import worker from "./src/index.js";
import { renderMarkup } from "./src/markup.js";

const KEY = "test-owner-key-123456";
const env = { DB: localDb(), ADMIN_TOKEN: "test-owner-key-123456", RATE_SALT: "salt" };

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

for (let i = 0; i < 10; i++) await call("POST", "/feedback", { message: "hi" }, null, "203.0.113.9");
assert.equal((await call("POST", "/feedback", { message: "hi" }, null, "203.0.113.9")).status, 429);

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

// One answer per phone, only for a running poll and one of its choices.
const poll = (await call("GET", "/prompts.json")).data.prompts[0];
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
// The store list for hiding apps: owner only, and accepted apps are in it.
env.CATALOG_URL = "data:application/json," + encodeURIComponent(JSON.stringify([{ id: "listed-app", name: "Listed", packageName: "org.listed.app" }]));
assert.equal((await call("GET", "/admin/apps")).status, 401);
const store = (await call("GET", "/admin/apps", null, KEY)).data.apps;
assert.equal(store.find((app) => app.id === "listed-app").package, "org.listed.app");
assert.ok((await data()).posts.every((post) => typeof post.likes === "number"));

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

console.log("worker tests ok");
