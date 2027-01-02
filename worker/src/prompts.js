// Announcements, polls and pop-ups: what the dashboard may save, and what phones are told.
import { keepIcon } from "./pictures.js";
import { ApiError, hex, text } from "./shared.js";

/** Where a button can lead inside the app. The app has the same list (Place in Prompts.kt), and a test compares them. */
export const PLACES = {
  share: "Share to Handset: how it works",
  savings: "What you could save",
  scan: "Scan this phone",
  plan: "My plan",
  debloat: "Clean up built-in apps",
  updates: "Updates",
  tv: "TV apps",
  pc: "Computer apps",
  morphe: "Morphe store",
  reseam: "Reseam store",
  shizuku: "Shizuku store",
  radar: "Radar",
  community: "Community",
  submit: "Submit an app",
  rewards: "Rewards",
  account: "Account",
  links: "Open links in Handset",
  nowait: "Skip the 24-hour wait",
  installs: "How apps install",
  credits: "Hall of credits",
  feedback: "Send feedback",
  messages: "Devs messages",
  guide: "The guide",
  settings: "Settings",
};
export const COLORS = { money: "Green", give: "Pink", share: "Sky", clean: "Orange", screen: "Blue", fresh: "Yellow", plain: "Teal" };
const LAYOUTS = ["badge", "top", "picture"];
/** The first version that knows pictures, colours, and buttons that lead into the app. */
const DESIGNED = 14;

const DAY = /^\d{4}-\d{2}-\d{2}$/;
const day = (value, label) => {
  const found = text(value, label, 10, { required: false });
  if (found && !DAY.test(found)) throw new ApiError(400, `Write the ${label.toLowerCase()} as 2027-01-31`);
  return found;
};
const count = (value, most) => Math.min(most, Math.max(0, Math.trunc(Number(value)) || 0));
const oneOf = (value, list, other) => (list.includes(value) ? value : other);

/** "https://…", "app:<id>", "place:<name>" or "close". */
function buttonsOf(value) {
  if (!Array.isArray(value)) return [];
  if (value.length > 3) throw new ApiError(400, "A pop-up can have up to three buttons");
  return value.map((item) => {
    const label = text(item?.label, "Button words", 40);
    const to = text(item?.to, `Where "${label}" leads`, 500);
    const [kind, name] = [to.slice(0, to.indexOf(":")), to.slice(to.indexOf(":") + 1)];
    const known =
      to === "close" || (to.startsWith("https://") && URL.canParse(to)) || (kind === "app" && /^[A-Za-z0-9._-]{1,100}$/.test(name)) || (kind === "place" && Object.hasOwn(PLACES, name));
    if (!known) throw new ApiError(400, `Choose where "${label}" leads. A link must start with https://`);
    return { label, to };
  });
}

export async function promptList(env, value) {
  if (!Array.isArray(value) || value.length > 40) throw new ApiError(400, "Too many announcements. Remove an old one first.");
  const list = [];
  for (const item of value) {
    const type = oneOf(item?.type, ["announcement", "poll", "feedback"], "announcement");
    const options = (Array.isArray(item.options) ? item.options : []).slice(0, 6).map((option) => text(option, "Choice", 200));
    if (type === "poll" && options.length < 2) throw new ApiError(400, "A poll needs two or more choices");
    const ctaUrl = text(item.ctaUrl, "Button link", 500, { required: false });
    if (ctaUrl && !ctaUrl.startsWith("https://")) throw new ApiError(400, "The button link must start with https://");
    const picture = await keepIcon(env, item.picture, "picture link");
    const layout = oneOf(item.layout, LAYOUTS, "badge");
    if (layout !== "badge" && !picture) throw new ApiError(400, "Add a picture, or choose the layout without one");
    const [startsAt, expiresAt] = [day(item.startsAt, "First day"), day(item.expiresAt, "Last day")];
    if (startsAt && expiresAt && startsAt > expiresAt) throw new ApiError(400, "The last day is before the first day");
    list.push({
      id: text(item.id, "Id", 60, { required: false }) || hex(crypto.getRandomValues(new Uint8Array(6))),
      type,
      priority: item.priority === "important" ? "important" : "normal",
      title: text(item.title, "Title", 120),
      body: text(item.body, "Message", 1000, { required: false }),
      options,
      ctaLabel: text(item.ctaLabel, "Button words", 40, { required: false }),
      ctaUrl,
      buttons: buttonsOf(item.buttons),
      picture,
      layout,
      label: text(item.label, "Small words on top", 30, { required: false }),
      color: Object.hasOwn(COLORS, item.color ?? "") ? item.color : "",
      closeLabel: text(item.closeLabel, "Close button words", 30, { required: false }),
      repeat: item.repeat === "daily" ? "daily" : "",
      minLaunches: count(item.minLaunches, 1000),
      minVersionCode: count(item.minVersionCode, 1e6),
      startsAt,
      expiresAt,
      newcomers: item.newcomers === true,
      paused: item.paused === true,
    });
  }
  return list;
}

/** What phones may see today. Version 2.0.4 and older know one button with a web link, and nothing else here. */
export function forPhones(prompts, today = new Date().toISOString().slice(0, 10)) {
  return prompts
    .filter((prompt) => !prompt.paused && !(prompt.startsAt > today))
    .map(({ paused, startsAt, ...prompt }) => {
      const buttons = prompt.buttons ?? [];
      const web = buttons.find((button) => button.to.startsWith("https://"));
      const needsNew = prompt.layout === "picture" || buttons.some((button) => /^(app|place):/.test(button.to));
      return {
        ...prompt,
        ...(web && { ctaLabel: web.label, ctaUrl: web.to }),
        ...(needsNew && { minVersionCode: Math.max(prompt.minVersionCode ?? 0, DESIGNED) }),
        // One planned for later counts as sent on its first day, or a phone set up in between would never see it.
        ...(startsAt > (prompt.createdAt ?? "") && { createdAt: startsAt, sentAt: Date.parse(startsAt) }),
      };
    })
    // Phones pop up the last one.
    .sort((a, b) => (a.sentAt ?? 0) - (b.sentAt ?? 0));
}
