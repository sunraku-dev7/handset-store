// Runs the server on this computer, to try it before deploying: `node worker/dev.mjs`.
// The writing page is then at http://127.0.0.1:8787/write, the owner dashboard at /admin with the
// key "local-owner-key-123456", and data stays in worker/local.sqlite.
import { createServer } from "node:http";
import { fileURLToPath } from "node:url";
import { localDb } from "./local-db.mjs";
import worker from "./src/index.js";

const port = Number(process.env.PORT ?? 8787);
const env = {
  DB: localDb(process.env.HANDSET_DB ?? fileURLToPath(new URL("./local.sqlite", import.meta.url))),
  ADMIN_TOKEN: process.env.HANDSET_ADMIN_TOKEN ?? "local-owner-key-123456",
  RATE_SALT: "local",
};

createServer(async (incoming, outgoing) => {
  const chunks = [];
  let size = 0;
  for await (const chunk of incoming) {
    size += chunk.length;
    if (size > 2 * 1024 * 1024) return outgoing.writeHead(413).end();
    chunks.push(chunk);
  }
  // Picture links use the address the page was opened with.
  const host = incoming.headers.host === `localhost:${port}` ? incoming.headers.host : `127.0.0.1:${port}`;
  const request = new Request(`http://${host}${incoming.url}`, {
    method: incoming.method,
    headers: incoming.headers,
    body: ["GET", "HEAD"].includes(incoming.method) ? undefined : Buffer.concat(chunks),
  });
  const response = await worker.fetch(request, env);
  outgoing.writeHead(response.status, Object.fromEntries(response.headers));
  outgoing.end(Buffer.from(await response.arrayBuffer()));
}).listen(port, "127.0.0.1", () => console.log(`http://127.0.0.1:${port}/admin`));
