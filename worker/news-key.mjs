// Makes the pair of keys for the signed notices: `node worker/news-key.mjs`.
// The secret half goes straight to Cloudflare and is never written to disk or shown. The public half
// goes into gradle.properties. Running it again replaces both, and every app built before that goes
// back to asking the server once a day until it is updated.
import { spawnSync } from "node:child_process";
import { generateKeyPairSync } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const { publicKey, privateKey } = generateKeyPairSync("ec", {
  namedCurve: "P-256",
  publicKeyEncoding: { type: "spki", format: "der" },
  privateKeyEncoding: { type: "pkcs8", format: "der" },
});
const saved = spawnSync("npx", ["wrangler", "secret", "put", "NEWS_KEY"], {
  cwd: fileURLToPath(new URL(".", import.meta.url)),
  input: privateKey.toString("base64"),
  stdio: ["pipe", "inherit", "inherit"],
});
if (saved.status !== 0) {
  console.error("The key was not saved, so nothing has changed.");
  process.exit(1);
}
const path = fileURLToPath(new URL("../gradle.properties", import.meta.url));
const lines = readFileSync(path, "utf8").trimEnd().split("\n").filter((line) => !line.startsWith("handset.news.key="));
writeFileSync(path, [...lines, `handset.news.key=${publicKey.toString("base64")}`, ""].join("\n"));
console.log("Done. The public key is in gradle.properties. Build the app again.");
