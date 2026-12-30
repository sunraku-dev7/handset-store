// A shared copy of GitHub release info, for phones that have used up GitHub's hourly allowance.
import { getCached, setCached } from "./cache.js";
import { ApiError } from "./shared.js";

const FRESH_MS = 30 * 60 * 1000;
const KEEP_MS = 7 * 24 * 60 * 60 * 1000;

// Only what the app reads, so a row stays small.
const slim = (release) => ({
  tag_name: release.tag_name,
  name: release.name,
  prerelease: release.prerelease,
  draft: release.draft,
  published_at: release.published_at,
  html_url: release.html_url,
  body: String(release.body ?? "").slice(0, 4000),
  assets: (release.assets ?? []).map((asset) => ({
    name: asset.name,
    size: asset.size,
    digest: asset.digest,
    content_type: asset.content_type,
    updated_at: asset.updated_at,
    browser_download_url: asset.browser_download_url,
  })),
});

async function ask(env, path) {
  const headers = { "user-agent": "handset-store-worker", accept: "application/vnd.github+json" };
  // Without a token GitHub counts every request from this host's shared addresses together.
  if (env.GITHUB_TOKEN) headers.authorization = `Bearer ${env.GITHUB_TOKEN}`;
  const response = await fetch(`https://api.github.com/repos/${path}`, { headers, signal: AbortSignal.timeout(8000) }).catch(() => null);
  if (!response?.ok) return null;
  const data = await response.json().catch(() => null);
  if (!data) return null;
  return JSON.stringify(Array.isArray(data) ? data.map(slim) : slim(data));
}

// GitHub's ordinary pages have far more room than its API, so they stand in when the API refuses.
// shortcut: they carry no release notes, and only the last five releases; a token brings both back.
const web = (url, init) =>
  fetch(url, { headers: { "user-agent": "handset-store-worker" }, signal: AbortSignal.timeout(8000), ...init }).catch(() => null);
const UNITS = { Bytes: 1, KB: 1024, MB: 1024 ** 2, GB: 1024 ** 3 };

async function pageAssets(name, tag) {
  const response = await web(`https://github.com/${name}/releases/expanded_assets/${encodeURI(tag)}`);
  if (!response?.ok) return [];
  return (await response.text()).split("<li").flatMap((row) => {
    const href = row.match(/href="(\/[^"]+\/releases\/download\/[^"]+)"/)?.[1];
    if (!href) return [];
    const size = row.match(/>([\d.]+) (Bytes|KB|MB|GB)</);
    return [
      {
        name: decodeURIComponent(href.split("/").pop()),
        size: size ? Math.round(size[1] * UNITS[size[2]]) : 0,
        browser_download_url: `https://github.com${href}`,
      },
    ];
  });
}

async function fromWeb(name, latest) {
  const redirect = await web(`https://github.com/${name}/releases/latest`, { redirect: "manual" });
  const stable = decodeURIComponent(redirect?.headers.get("location")?.split("/releases/tag/")[1] ?? "");
  const release = async (tag, prerelease, published) => {
    const assets = await pageAssets(name, tag);
    if (!assets.length) return null;
    const html = `https://github.com/${name}/releases/tag/${encodeURI(tag)}`;
    return { tag_name: tag, name: tag, prerelease, draft: false, published_at: published, html_url: html, body: "", assets };
  };
  if (latest) return stable ? release(stable, false) : null;
  const feed = await web(`https://github.com/${name}/releases.atom`);
  const found = feed?.ok
    ? [...(await feed.text()).matchAll(/<entry>[\s\S]*?<updated>([^<]+)<\/updated>[\s\S]*?\/releases\/tag\/([^"]+)"/g)]
    : [];
  const tags = found.slice(0, 5).map(([, updated, tag]) => ({ tag: decodeURIComponent(tag), updated }));
  if (stable && !tags.some((entry) => entry.tag === stable)) tags.push({ tag: stable });
  // Anything listed above the newest full release is a prerelease.
  const newer = stable ? tags.findIndex((entry) => entry.tag === stable) : tags.length;
  const list = (await Promise.all(tags.map((entry, i) => release(entry.tag, i < newer, entry.updated)))).filter(Boolean);
  return list.length ? list : null;
}

function cachedJson(data) {
  return new Response(JSON.stringify(data), {
    status: 200,
    headers: { "content-type": "application/json", "cache-control": "public, max-age=300" },
  });
}

export async function releases(env, owner, repo, latest) {
  const name = `${owner}/${repo}`.toLowerCase();
  const path = `${name}/releases${latest ? "/latest" : "?per_page=15"}`;
  const memKey = `gh:${path}`;
  let d1Locked = false;
  let saved = null;
  try {
    saved = await env.DB.prepare("SELECT body, fetched_at FROM github_cache WHERE path = ?").bind(path).first();
  } catch {
    d1Locked = true;
  }
  if (d1Locked) {
    const fallbackMem = getCached(env, memKey);
    if (fallbackMem) return cachedJson(fallbackMem);
  }
  if (saved && Date.now() - saved.fetched_at < FRESH_MS) {
    const parsed = JSON.parse(saved.body);
    setCached(env, memKey, parsed, FRESH_MS);
    return cachedJson(parsed);
  }
  let body = await ask(env, path);
  if (!body) {
    const read = await fromWeb(name, latest);
    body = read && JSON.stringify(read);
  }
  if (!body) {
    // An older copy beats nothing.
    if (saved) return cachedJson(JSON.parse(saved.body));
    throw new ApiError(502, "GitHub didn't answer");
  }
  const parsed = JSON.parse(body);
  setCached(env, memKey, parsed, FRESH_MS);
  if (!d1Locked) {
    try {
      if (Math.random() < 0.05) {
        await env.DB.prepare("DELETE FROM github_cache WHERE fetched_at < ?").bind(Date.now() - KEEP_MS).run();
      }
      await env.DB.prepare(
        "INSERT INTO github_cache (path, body, fetched_at) VALUES (?, ?, ?) ON CONFLICT (path) DO UPDATE SET body = excluded.body, fetched_at = excluded.fetched_at",
      )
        .bind(path, body, Date.now())
        .run();
    } catch {
      // Edge + isolate cache keep serving if D1 hits its daily limit.
    }
  }
  return cachedJson(parsed);
}
