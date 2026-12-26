// Small helpers used by the public routes and the owner dashboard.

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

export const json = (data, status = 200) =>
  new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });

export const hex = (buffer) => [...new Uint8Array(buffer)].map((b) => b.toString(16).padStart(2, "0")).join("");

export const sha256 = async (text) => hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));

export function text(value, name, max, { required = true, min = 1 } = {}) {
  const trimmed = typeof value === "string" ? value.trim() : "";
  if (!trimmed) {
    if (required) throw new ApiError(400, `${name} is required`);
    return "";
  }
  if (trimmed.length < min || trimmed.length > max) {
    throw new ApiError(400, `${name} must be ${min} to ${max} characters`);
  }
  return trimmed;
}

export function webUrl(value, name, { required = true, httpsOnly = false } = {}) {
  const raw = text(value, name, 500, { required });
  if (!raw) return "";
  let parsed;
  try {
    parsed = new URL(raw);
  } catch {
    throw new ApiError(400, `${name} is not a link`);
  }
  const allowed = httpsOnly ? ["https:"] : ["https:", "http:"];
  if (!allowed.includes(parsed.protocol)) throw new ApiError(400, `${name} must be a web link`);
  return parsed.href;
}

export const username = (value) => {
  const name = String(value ?? "").trim().toLowerCase();
  if (!/^[a-z0-9_]{3,24}$/.test(name)) {
    throw new ApiError(400, "Username must be 3 to 24 letters, digits or underscores");
  }
  return name;
};

// The owner's name, and anything that reads like it, is closed to everyone else.
export const OWNER = "sunraku";
// Digits and letters from other alphabets that pass for the ones in that name.
const LOOKALIKE = { 0: "o", 4: "a", 5: "s", "@": "a", $: "s", "ѕ": "s", "а": "a", "к": "k", "υ": "u", "ո": "n", "г": "r" };
export function readsAsOwner(value) {
  const name = String(value ?? "").normalize("NFKD").toLowerCase();
  const swapped = [...name].map((char) => LOOKALIKE[char] ?? char).join("");
  // Tried both ways, so a digit can stand for a letter or just sit in between.
  return [name, swapped].some((text) => text.replace(/[^a-z]/g, "").replace(/(.)\1+/g, "$1").includes(OWNER));
}

// One address per project, so the same app is not requested twice.
export function projectUrl(value) {
  const url = new URL(webUrl(value, "Source link", { httpsOnly: true }));
  const host = url.hostname.replace(/^www\./, "");
  const parts = url.pathname.split("/").filter(Boolean);
  if (host === "f-droid.org") {
    const name = parts[parts.indexOf("packages") + 1];
    if (parts.includes("packages") && name) return `https://f-droid.org/packages/${name}`;
    throw new ApiError(400, "Use the app's F-Droid page");
  }
  if (!["github.com", "gitlab.com", "codeberg.org"].includes(host)) {
    throw new ApiError(400, "Use a GitHub, GitLab, Codeberg or F-Droid link");
  }
  if (parts.length < 2) throw new ApiError(400, "Link to the project, not just the site");
  return `https://${host}/${parts[0]}/${parts[1].replace(/\.git$/, "")}`.toLowerCase();
}
