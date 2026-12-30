// Zero-dependency Turso (libSQL HTTP v2 pipeline) adapter matching Cloudflare D1's prepare/bind interface.
// Reuses one client object per (url, token) so cache.js WeakMap keying works identically to env.DB.

const clients = new Map();

function normalizeUrl(raw) {
  return String(raw ?? "")
    .trim()
    .replace(/^libsql:\/\//i, "https://")
    .replace(/\/+$/, "");
}

function toBase64(bytes) {
  const view = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let out = "";
  const chunk = 0x8000;
  for (let i = 0; i < view.length; i += chunk) {
    out += String.fromCharCode(...view.subarray(i, i + chunk));
  }
  return btoa(out);
}

function fromBase64(b64) {
  const raw = atob(b64);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

export function encodeArg(value) {
  if (value === null || value === undefined) return { type: "null" };
  if (typeof value === "boolean") return { type: "integer", value: value ? "1" : "0" };
  if (typeof value === "bigint") return { type: "integer", value: value.toString() };
  if (typeof value === "number") {
    if (!Number.isFinite(value)) return { type: "null" };
    return Number.isInteger(value) ? { type: "integer", value: String(value) } : { type: "float", value };
  }
  if (value instanceof Uint8Array || value instanceof ArrayBuffer) {
    return { type: "blob", base64: toBase64(value) };
  }
  return { type: "text", value: String(value) };
}

export function decodeCell(cell) {
  if (!cell || cell.type === "null") return null;
  if (cell.type === "integer") return Number(cell.value);
  if (cell.type === "float") return Number(cell.value);
  if (cell.type === "blob") return fromBase64(cell.base64 ?? "");
  return cell.value ?? null;
}

function decodeRows(result) {
  const cols = (result?.cols ?? []).map((col) => col.name);
  return (result?.rows ?? []).map((row) => {
    const obj = {};
    for (let i = 0; i < cols.length; i++) obj[cols[i]] = decodeCell(row[i]);
    return obj;
  });
}

async function pipeline(endpoint, token, stmts) {
  const requests = [
    ...stmts.map((stmt) => ({
      type: "execute",
      stmt: { sql: stmt.sql, args: (stmt.args ?? []).map(encodeArg) },
    })),
    { type: "close" },
  ];
  const response = await fetch(`${endpoint}/v2/pipeline`, {
    method: "POST",
    headers: {
      authorization: `Bearer ${token}`,
      "content-type": "application/json",
    },
    body: JSON.stringify({ requests }),
  });
  if (!response.ok) {
    const msg = await response.text().catch(() => "");
    throw new Error(`Turso HTTP ${response.status}: ${msg.slice(0, 200)}`);
  }
  const data = await response.json();
  return stmts.map((_, idx) => {
    const entry = data.results?.[idx];
    if (!entry || entry.type !== "ok") {
      throw new Error(entry?.error?.message ?? "Turso query failed");
    }
    return entry.response?.result ?? {};
  });
}

export function tursoDb(url, authToken) {
  const endpoint = normalizeUrl(url);
  const token = String(authToken ?? "").trim();
  const key = `${endpoint}|${token}`;
  const cached = clients.get(key);
  if (cached) return cached;

  const execOne = async (sql, args) => (await pipeline(endpoint, token, [{ sql, args }]))[0];
  const statement = (sql, args = []) => ({
    sql,
    args,
    bind: (...values) => statement(sql, values),
    first: async () => decodeRows(await execOne(sql, args))[0] ?? null,
    all: async () => ({ results: decodeRows(await execOne(sql, args)) }),
    run: async () => {
      const res = await execOne(sql, args);
      return {
        success: true,
        meta: {
          changes: res.affected_row_count ?? 0,
          last_row_id: res.last_insert_rowid != null ? Number(res.last_insert_rowid) : 0,
        },
      };
    },
  });

  const db = {
    prepare: (sql) => statement(sql),
    batch: async (stmts) => {
      const results = await pipeline(endpoint, token, stmts);
      return results.map((res) => ({ success: true, results: decodeRows(res) }));
    },
    exec: async (sql) => {
      const chunks = sql
        .split(/;\s*(?:\r?\n|$)/)
        .map((s) => s.trim())
        .filter(Boolean);
      if (chunks.length) await pipeline(endpoint, token, chunks.map((chunk) => ({ sql: chunk })));
    },
  };
  clients.set(key, db);
  return db;
}

export function resolveDb(env) {
  if (env?.TURSO_URL && env?.TURSO_AUTH_TOKEN) {
    return { ...env, DB: tursoDb(env.TURSO_URL, env.TURSO_AUTH_TOKEN) };
  }
  return env;
}
