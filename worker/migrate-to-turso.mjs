// Applies schema.sql to a Turso database and copies every table from Cloudflare D1 into Turso.
// Usage:
//   TURSO_URL="libsql://..." TURSO_AUTH_TOKEN="..." node worker/migrate-to-turso.mjs --schema-only
//   TURSO_URL="libsql://..." TURSO_AUTH_TOKEN="..." CLOUDFLARE_API_TOKEN="..." node worker/migrate-to-turso.mjs
// If CLOUDFLARE_API_TOKEN is omitted, reads the OAuth token from ~/.config/.wrangler/config/default.toml.
import { readFileSync } from "node:fs";
import { tursoDb } from "./src/db.js";

const DEFAULT_ACCOUNT_ID = "75f5b2cb98b1b0a4481b5992c332283b";
const DEFAULT_D1_ID = "101e9cf0-5393-4938-a15b-1f140ab64822";

const TABLES = [
  "users",
  "sessions",
  "submissions",
  "blog_posts",
  "share_cards",
  "app_votes",
  "responses",
  "rate_limits",
  "request_votes",
  "request_reports",
  "images",
  "settings",
  "request_comments",
  "request_owners",
  "post_likes",
  "request_approvals",
  "poll_votes",
  "dev_messages",
  "github_cache",
];

function hexToBytes(hex) {
  const bytes = new Uint8Array(hex.length / 2);
  for (let i = 0; i < bytes.length; i++) {
    bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  }
  return bytes;
}

function readWranglerToken() {
  if (process.env.CLOUDFLARE_API_TOKEN) return process.env.CLOUDFLARE_API_TOKEN.trim();
  const home = process.env.HOME || "";
  const raw = readFileSync(`${home}/.config/.wrangler/config/default.toml`, "utf8");
  const match = raw.match(/oauth_token\s*=\s*"([^"]+)"/);
  if (!match) throw new Error("Set CLOUDFLARE_API_TOKEN or log in with Wrangler first");
  return match[1];
}

async function queryD1(accountId, dbId, token, sql) {
  const response = await fetch(`https://api.cloudflare.com/client/v4/accounts/${accountId}/d1/database/${dbId}/query`, {
    method: "POST",
    headers: {
      authorization: `Bearer ${token}`,
      "content-type": "application/json",
    },
    body: JSON.stringify({ sql }),
  });
  const data = await response.json();
  if (!response.ok || !data.success) {
    const err = data.errors?.[0];
    throw new Error(`D1 error ${err?.code ?? response.status}: ${err?.message ?? "Request failed"}`);
  }
  return data.result?.[0]?.results ?? [];
}

async function copyTable(accountId, dbId, cfToken, turso, table) {
  const info = await turso.prepare(`PRAGMA table_info(${table})`).all();
  const cols = info.results.map((r) => r.name);
  const blobCols = new Set(info.results.filter((r) => String(r.type).toUpperCase() === "BLOB").map((r) => r.name));
  const selectCols = cols.map((col) => (blobCols.has(col) ? `HEX(${col}) AS ${col}` : col)).join(", ");
  const hasId = cols.includes("id");
  const rows = [];
  if (hasId) {
    let after = 0;
    const batchSize = table === "images" ? 20 : 500;
    const isIntId = info.results.find((r) => r.name === "id")?.type?.toUpperCase() === "INTEGER";
    if (isIntId) {
      while (true) {
        const chunk = await queryD1(accountId, dbId, cfToken, `SELECT ${selectCols} FROM ${table} WHERE id > ${after} ORDER BY id LIMIT ${batchSize}`);
        rows.push(...chunk);
        if (chunk.length < batchSize) break;
        after = chunk[chunk.length - 1].id;
      }
    } else {
      rows.push(...(await queryD1(accountId, dbId, cfToken, `SELECT ${selectCols} FROM ${table}`)));
    }
  } else {
    rows.push(...(await queryD1(accountId, dbId, cfToken, `SELECT ${selectCols} FROM ${table}`)));
  }

  if (!rows.length) {
    console.log(`  ${table}: 0 rows`);
    return;
  }

  const placeholders = cols.map(() => "?").join(", ");
  const sql = `INSERT OR REPLACE INTO ${table} (${cols.join(", ")}) VALUES (${placeholders})`;
  const chunkSize = table === "images" ? 5 : 100;
  for (let i = 0; i < rows.length; i += chunkSize) {
    const slice = rows.slice(i, i + chunkSize).map((row) => ({
      sql,
      args: cols.map((col) => {
        const val = row[col];
        if (val == null) return null;
        return blobCols.has(col) ? hexToBytes(String(val)) : val;
      }),
    }));
    await turso.batch(slice);
  }
  const verify = await turso.prepare(`SELECT COUNT(*) AS n FROM ${table}`).first();
  console.log(`  ${table}: copied ${rows.length} rows (Turso has ${verify.n})`);
}

const tursoUrl = process.env.TURSO_URL;
const tursoToken = process.env.TURSO_AUTH_TOKEN;
if (!tursoUrl || !tursoToken) {
  console.error("Missing TURSO_URL or TURSO_AUTH_TOKEN env vars.");
  process.exit(1);
}

const turso = tursoDb(tursoUrl, tursoToken);
const schema = readFileSync(new URL("./schema.sql", import.meta.url), "utf8");
await turso.exec(schema);
console.log("Turso schema + indexes applied.");

if (process.argv.includes("--schema-only")) {
  process.exit(0);
}

const accountId = process.env.CLOUDFLARE_ACCOUNT_ID || DEFAULT_ACCOUNT_ID;
const d1Id = process.env.CLOUDFLARE_D1_ID || DEFAULT_D1_ID;
const cfToken = readWranglerToken();

console.log(`Migrating tables from D1 (${d1Id}) -> Turso...`);
for (const table of TABLES) {
  await copyTable(accountId, d1Id, cfToken, turso, table);
}
console.log("Migration complete!");
