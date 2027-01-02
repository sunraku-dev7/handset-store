// Who is asking, and how often they may. Used by every route that changes something.
import { ApiError, sha256 } from "./shared.js";

const MAX_BODY = 64 * 1024;

export async function body(request) {
  const raw = await request.text();
  if (raw.length > MAX_BODY) throw new ApiError(413, "Request is too large");
  try {
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) return parsed;
  } catch {
    // handled below
  }
  throw new ApiError(400, "Expected a JSON object");
}

// Only a salted hash of the address or account is stored.
export const rateBucket = (env, request, action, who = request.headers.get("cf-connecting-ip") ?? "unknown") =>
  sha256(`${env.RATE_SALT ?? ""}:${action}:${who}`);

// Mobile networks put thousands of phones behind one address, so the allowance belongs to the account or
// the phone. The address only keeps a much wider ceiling, since anyone can make more of either.
const SHARED = 20;

export async function limit(env, request, action, max, windowMs, user) {
  const now = Date.now();
  if (Math.random() < 0.05) {
    await env.DB.prepare("DELETE FROM rate_limits WHERE resets_at < ?").bind(now).run();
  }
  const count = async (bucket, allowed) => {
    const row = await env.DB.prepare(
      `INSERT INTO rate_limits (bucket, hits, resets_at) VALUES (?, 1, ?)
       ON CONFLICT (bucket) DO UPDATE SET hits = hits + 1 RETURNING hits`,
    )
      .bind(bucket, now + windowMs)
      .first();
    if (row.hits > allowed) throw new ApiError(429, "Please try again in a little while.");
  };
  const phone = request.headers.get("x-device-id")?.slice(0, 100);
  const who = user?.id ? `user:${user.id}` : phone ? `phone:${phone}` : "";
  if (who) await count(await rateBucket(env, request, action, who), max);
  // Guessing the owner key gets no extra room.
  await count(await rateBucket(env, request, action), action === "owner" ? max : max * SHARED);
}

export const bearer = (request) => request.headers.get("authorization")?.replace(/^Bearer /, "") ?? "";

export async function currentUser(env, request) {
  const token = bearer(request);
  const user = token
    ? await env.DB.prepare(
        `SELECT users.id, users.username, users.trusted, users.display_name, users.bio, users.link, users.avatar FROM sessions JOIN users ON users.id = sessions.user_id
         WHERE token_hash = ? AND expires_at > ? AND banned = 0`,
      )
        .bind(await sha256(token), Date.now())
        .first()
    : null;
  if (!user) throw new ApiError(401, "Sign in first");
  return user;
}

// Voting and reporting need no account. The app sends a random id, and only a salted hash of it is stored.
export async function deviceId(env, request) {
  const device = request.headers.get("x-device-id") ?? "";
  if (!/^[A-Za-z0-9-]{16,64}$/.test(device)) return "";
  return sha256(`${env.RATE_SALT ?? ""}:device:${device}`);
}

// A vote belongs to the account when signed in, otherwise to the phone.
export async function voterFor(env, request) {
  const user = bearer(request) ? await currentUser(env, request) : null;
  return { user, voter: user ? `user:${user.id}` : await deviceId(env, request) };
}
