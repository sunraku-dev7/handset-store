// Pictures kept in the database: uploads from phones and the dashboard, and copies of linked icons.
import { ApiError, hex, OWN, pictureUrl, text } from "./shared.js";

// A database row holds up to 2 MB. Editors shrink pictures well below this.
export const MAX_IMAGE = 900 * 1024;

// The file's own first bytes decide its type, not what the sender claims.
function imageType(bytes) {
  const starts = (at, ...values) => values.every((value, i) => bytes[at + i] === value);
  if (starts(0, 0xff, 0xd8, 0xff)) return "image/jpeg";
  if (starts(0, 0x89, 0x50, 0x4e, 0x47)) return "image/png";
  if (starts(0, 0x52, 0x49, 0x46, 0x46) && starts(8, 0x57, 0x45, 0x42, 0x50)) return "image/webp";
  return "";
}

/** Keeps a picture and returns its address here. */
export async function storeImage(env, bytes, owner) {
  if (bytes.length > MAX_IMAGE) throw new ApiError(413, "Picture is too large");
  const type = imageType(bytes);
  if (!type) throw new ApiError(400, "Use a JPEG, PNG or WebP picture");
  const id = hex(crypto.getRandomValues(new Uint8Array(12)));
  await env.DB.prepare("INSERT INTO images (id, user_id, type, data, created_at) VALUES (?, ?, ?, ?, ?)")
    .bind(id, owner, type, bytes, Date.now())
    .run();
  return `${OWN.origin}/img/${id}`;
}

const get = (url, accept) =>
  fetch(url, { headers: { "user-agent": "Mozilla/5.0 (handset-store-worker)", accept }, signal: AbortSignal.timeout(8000) }).catch(() => null);

// People often paste the page a picture is on. Pages name the picture that stands for them.
const pagePicture = (html, base) => {
  const tag = html.match(/<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image)["'][^>]*>/i)?.[0] ?? html.match(/<link[^>]+rel=["']apple-touch-icon[^>]*>/i)?.[0];
  const link = tag?.match(/(?:content|href)=["']([^"']+)["']/i)?.[1]?.replace(/&amp;/g, "&");
  return link ? new URL(link, base).href : "";
};

/**
 * The address to use for an icon link from the dashboard. Links from sites phones do not load pictures
 * from are copied here. Says what is wrong instead of dropping the link.
 */
export async function keepIcon(env, value, what = "icon link") {
  const link = text(value, `The ${what}`, 1000, { required: false });
  if (!link) return "";
  const known = pictureUrl(link);
  if (known) return known;
  if (!/^https:\/\//i.test(link)) throw new ApiError(400, `The ${what} must start with https://. You can also upload the picture.`);
  let response = await get(link, "image/webp,image/png,image/jpeg,text/html;q=0.5");
  if (response?.ok && response.headers.get("content-type")?.includes("text/html")) {
    const inside = pagePicture((await response.text()).slice(0, 500_000), link);
    response = inside.startsWith("https://") ? await get(inside, "image/webp,image/png,image/jpeg") : null;
  }
  if (!response?.ok || Number(response.headers.get("content-length") ?? 0) > MAX_IMAGE) {
    throw new ApiError(400, `No picture could be loaded from that ${what}. Upload the picture instead.`);
  }
  return storeImage(env, new Uint8Array(await response.arrayBuffer()), 0).catch((error) => {
    throw new ApiError(400, `That ${what} didn't work: ${error.message}. Upload the picture instead.`);
  });
}
