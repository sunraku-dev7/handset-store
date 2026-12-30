// Short-lived per-database isolate cache plus safe edge cache purge helpers.
// Keying by env.DB keeps every test database isolated while cutting repeat DB reads in production.
import { OWN } from "./shared.js";

const stores = new WeakMap();

function storeFor(env) {
  const key = env?.DB ?? env;
  let map = stores.get(key);
  if (!map) {
    map = new Map();
    stores.set(key, map);
  }
  return map;
}

export function getCached(env, key) {
  const hit = storeFor(env).get(key);
  return hit && hit.expires > Date.now() ? hit.value : null;
}

export async function remember(env, key, ttlMs, load, { staleFallback = false } = {}) {
  const map = storeFor(env);
  const now = Date.now();
  const hit = map.get(key);
  if (hit && hit.expires > now) return hit.value;
  try {
    const value = await load();
    map.set(key, { value, expires: now + ttlMs });
    return value;
  } catch (error) {
    if (staleFallback && hit && "value" in hit) return hit.value;
    throw error;
  }
}

export function setCached(env, key, value, ttlMs) {
  storeFor(env).set(key, { value, expires: Date.now() + ttlMs });
}

export function forget(env, ...keys) {
  const map = storeFor(env);
  for (const key of keys) map.delete(key);
}

/** Read through Cloudflare's edge cache for public GET paths, keeping tests untouched when `caches` is absent. */
export async function edgeJson(request, maxAgeSec, build) {
  const edge = typeof caches !== "undefined" ? caches.default : null;
  const cacheUrl = new URL(request.url);
  cacheUrl.search = "";
  const cacheReq = new Request(cacheUrl.toString(), { method: "GET" });
  if (edge) {
    const hit = await edge.match(cacheReq).catch(() => null);
    if (hit) return hit;
  }
  const response = await build();
  const body = await response.text();
  const out = new Response(body, {
    status: response.status,
    headers: {
      "content-type": response.headers.get("content-type") ?? "application/json",
      "cache-control": `public, max-age=${maxAgeSec}`,
    },
  });
  if (edge && response.ok) {
    await edge.put(cacheReq, out.clone()).catch(() => null);
  }
  return out;
}

export async function purgeEdge(...paths) {
  const edge = typeof caches !== "undefined" ? caches.default : null;
  if (!edge || !OWN.origin) return;
  await Promise.all(paths.map((p) => edge.delete(new Request(`${OWN.origin}${p}`)).catch(() => null)));
}
