// The owner dashboard. The page holds no data: everything is asked for with the owner key.
import { LOGO } from "./logo.js";
import { COLORS, PLACES } from "./prompts.js";
import { page } from "./web.js";

const body = `
<style>
:root {
  color-scheme: light dark;
  --bg: #f4f5f8;
  --surface: #ffffff;
  --surface-2: #f9fafc;
  --soft: #ecedf2;
  --hover: #e2e4ec;
  --text: #12141a;
  --muted: #626977;
  --line: rgba(15, 20, 30, 0.09);
  --accent: #ff5a1f;
  --accent-hover: #ff6e38;
  --on-accent: #ffffff;
  --tint: rgba(255, 90, 31, 0.12);
  --danger: #dc2626;
  --ok: #138a49;
  --warn: #c77700;
  --blue: #2563eb;
  --glass: rgba(244, 245, 248, 0.84);
  --shadow: 0 1px 2px rgba(10, 14, 24, 0.04), 0 8px 24px rgba(10, 14, 24, 0.06);
  --radius: 16px;
}
@media (prefers-color-scheme: dark) {
  :root:not([data-theme="light"]) {
    --bg: #0b0c10;
    --surface: #14161c;
    --surface-2: #191c24;
    --soft: #212530;
    --hover: #2a2f3d;
    --text: #f3f5f8;
    --muted: #98a0b0;
    --line: rgba(255, 255, 255, 0.09);
    --accent: #ff6328;
    --accent-hover: #ff7a47;
    --on-accent: #ffffff;
    --tint: rgba(255, 99, 40, 0.15);
    --danger: #ff6b6b;
    --ok: #4ade80;
    --warn: #fbbf24;
    --blue: #60a5fa;
    --glass: rgba(11, 12, 16, 0.84);
    --shadow: 0 1px 0 rgba(255, 255, 255, 0.04) inset, 0 10px 30px rgba(0, 0, 0, 0.35);
  }
}
:root[data-theme="dark"] {
  --bg: #0b0c10;
  --surface: #14161c;
  --surface-2: #191c24;
  --soft: #212530;
  --hover: #2a2f3d;
  --text: #f3f5f8;
  --muted: #98a0b0;
  --line: rgba(255, 255, 255, 0.09);
  --accent: #ff6328;
  --accent-hover: #ff7a47;
  --on-accent: #ffffff;
  --tint: rgba(255, 99, 40, 0.15);
  --danger: #ff6b6b;
  --ok: #4ade80;
  --warn: #fbbf24;
  --blue: #60a5fa;
  --glass: rgba(11, 12, 16, 0.84);
  --shadow: 0 1px 0 rgba(255, 255, 255, 0.04) inset, 0 10px 30px rgba(0, 0, 0, 0.35);
}

*, *::before, *::after { box-sizing: border-box; }
html { -webkit-text-size-adjust: 100%; }
body {
  max-width: none;
  margin: 0;
  padding: 0;
  background: var(--bg);
  color: var(--text);
  font-family: ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
  font-size: 15px;
  line-height: 1.5;
  -webkit-font-smoothing: antialiased;
}
h1 { font-size: 1.65rem; font-weight: 750; margin: 0; letter-spacing: -0.025em; line-height: 1.2; }
h2 { font-size: 0.95rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.06em; color: var(--muted); margin: 1.5rem 0 0.75rem; }
img { margin: 0; border-radius: 0; }
a { color: var(--accent); text-decoration: none; }
a:hover { text-decoration: underline; }

button, .button {
  font: inherit;
  font-size: 0.92rem;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.45rem;
  min-height: 40px;
  padding: 0.45rem 0.95rem;
  border: 1px solid transparent;
  border-radius: 12px;
  background: var(--soft);
  color: var(--text);
  text-decoration: none;
  cursor: pointer;
  white-space: nowrap;
  touch-action: manipulation;
  transition: background-color 0.16s, border-color 0.16s, transform 0.12s, color 0.16s;
}
button:hover, .button:hover { background: var(--hover); text-decoration: none; }
button:active, .button:active { transform: scale(0.98); }
button.main { background: var(--accent); color: var(--on-accent); }
button.main:hover { background: var(--accent-hover); }
button.danger { background: transparent; color: var(--danger); border-color: rgba(220, 38, 38, 0.22); }
button.danger:hover { background: rgba(220, 38, 38, 0.1); }
button.solid-danger { background: var(--danger); color: #fff; }
button.solid-danger:hover { filter: brightness(1.08); }
button.icon-btn { width: 42px; min-height: 42px; padding: 0; border-radius: 12px; flex: none; }
:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }

input, textarea, select {
  width: 100%;
  font: inherit;
  font-size: 16px;
  min-height: 44px;
  padding: 0.55rem 0.85rem;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--surface-2);
  color: var(--text);
  margin: 0;
  transition: border-color 0.15s, box-shadow 0.15s;
}
input:focus, textarea:focus, select:focus {
  outline: none;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--tint);
}
textarea { min-height: 6.5rem; resize: vertical; }
.muted { color: var(--muted); opacity: 1; font-size: 0.86rem; }
.icon-field { display: flex; gap: 0.85rem; align-items: flex-start; margin-bottom: 0.85rem; }
.icon-field > div { flex: 1; min-width: 0; }
.icon-field .actions { margin-top: 0.5rem; align-items: center; }
.icon-preview .logo, .icon-preview .letter { width: 56px; height: 56px; border-radius: 14px; }
.editor { display: grid; grid-template-columns: minmax(0, 1fr) 300px; gap: 1.75rem; align-items: start; }
.editor form > button { margin: 1rem 0.5rem 0 0; }
.button-row { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 0.5rem; margin-bottom: 1.25rem; }
.button-row select, .button-row input:nth-of-type(2) { grid-column: 1 / -1; }
.design > button { margin-bottom: 1rem; }
.tick { display: flex; align-items: center; gap: 0.6rem; min-height: 44px; }
.tick input { width: 20px; min-height: 20px; margin: 0; accent-color: var(--accent); }
.prompt-picture { display: block; max-width: 100%; max-height: 180px; margin-top: 0.8rem; border-radius: 12px; }
.preview { position: sticky; top: 5.5rem; }
.phone { display: grid; place-items: center; min-height: 480px; padding: 1.5rem 1rem; border: 6px solid #2a2c33; border-radius: 34px; background: #08090b; }
.pop { display: flex; flex-direction: column; align-items: center; gap: 0.5rem; width: 100%; padding: 1.1rem; border-radius: 26px; background: #17181c; color: #f4f4f5; text-align: center; overflow-wrap: anywhere; }
.pop img { width: 100%; max-height: 240px; object-fit: contain; border-radius: 16px; }
.pop small { color: #a1a1aa; }
.pop b { font-size: 1.15rem; line-height: 1.25; }
.pop p { margin: 0; color: #a1a1aa; font-size: 0.9rem; white-space: pre-wrap; }
.pop-badge { display: grid; place-items: center; width: 48px; height: 48px; border-radius: 50%; }
.pop-badge svg { width: 24px; }
.pop-button, .pop-choice { width: 100%; padding: 0.65rem; border-radius: 99px; background: #2a2c33; font-size: 0.9rem; font-weight: 600; }
.pop-choice { border-radius: 12px; }
.pop-close { padding: 0.5rem; color: #a1a1aa; font-size: 0.9rem; }
[hidden] { display: none !important; }
@media (max-width: 900px) { .editor { grid-template-columns: minmax(0, 1fr); } .preview { position: static; max-width: 320px; margin: 0 auto; width: 100%; } }
.stars { color: var(--accent); letter-spacing: 0.08em; }
svg { width: 18px; height: 18px; flex: none; }

.mark {
  display: block;
  width: 34px;
  height: 34px;
  border-radius: 11px;
}

/* Sign-in screen */
#signin-wrap {
  min-height: 100dvh;
  display: grid;
  place-items: center;
  padding: 1.25rem;
  background: radial-gradient(circle at 50% 0%, var(--tint), transparent 55%), var(--bg);
}
#signin {
  width: min(24rem, 100%);
  padding: 2.25rem 1.65rem 1.65rem;
  border: 1px solid var(--line);
  border-radius: 24px;
  background: var(--surface);
  box-shadow: var(--shadow);
  text-align: center;
}
#signin .mark { margin: 0 auto 1rem; width: 56px; height: 56px; border-radius: 17px; }
#signin h1 { font-size: 1.5rem; }
#signin .muted { margin: 0.35rem 0 0; }
.key-field { position: relative; margin: 1.25rem 0 0.75rem; }
.key-field input { padding-right: 3rem; text-align: left; }
.key-toggle {
  position: absolute;
  right: 4px;
  top: 50%;
  transform: translateY(-50%);
  width: 36px;
  min-height: 36px;
  padding: 0;
  background: transparent;
  color: var(--muted);
  border-radius: 9px;
}
.key-toggle:hover { background: var(--soft); color: var(--text); }
#auth-error {
  margin: 0 0 0.85rem;
  padding: 0.55rem 0.75rem;
  border-radius: 10px;
  background: rgba(220, 38, 38, 0.12);
  color: var(--danger);
  font-size: 0.86rem;
  font-weight: 550;
  text-align: left;
}
#signin .main { width: 100%; min-height: 46px; }

/* App shell */
#app {
  display: grid;
  grid-template-columns: 16.75rem minmax(0, 1fr);
  min-height: 100dvh;
}
#drawer-backdrop { display: none; }
#mobile-bar, #mobile-pills { display: none; }

aside {
  position: sticky;
  top: 0;
  height: 100dvh;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 1.15rem 0.85rem;
  border-right: 1px solid var(--line);
  background: var(--surface);
  z-index: 30;
}
.brand {
  display: flex;
  gap: 0.7rem;
  align-items: center;
  padding: 0.15rem 0.5rem 0.95rem;
  border-bottom: 1px solid var(--line);
  margin-bottom: 0.4rem;
}
.brand-name { font-weight: 750; font-size: 1.02rem; line-height: 1.15; }
.brand-sub { font-size: 0.74rem; color: var(--muted); }
.close-drawer { display: none; margin-left: auto; }
.group {
  padding: 1rem 0.75rem 0.3rem;
  color: var(--muted);
  font-size: 0.7rem;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
}
aside nav button, aside nav .button, aside .foot button, aside .foot .button {
  justify-content: flex-start;
  width: 100%;
  background: transparent;
  color: var(--muted);
  gap: 0.7rem;
  padding: 0.45rem 0.75rem;
  min-height: 40px;
  border-radius: 11px;
  font-weight: 550;
}
aside nav button:hover, aside .foot button:hover, aside .foot .button:hover {
  background: var(--soft);
  color: var(--text);
}
aside nav button[aria-current="page"] {
  background: var(--tint);
  color: var(--accent);
  font-weight: 650;
}
.badge {
  margin-left: auto;
  min-width: 1.45rem;
  padding: 0 0.45rem;
  border-radius: 99px;
  background: var(--accent);
  color: var(--on-accent);
  font-size: 0.73rem;
  font-weight: 750;
  line-height: 1.38rem;
  text-align: center;
  font-variant-numeric: tabular-nums;
}
.foot {
  margin-top: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding-top: 0.85rem;
  border-top: 1px solid var(--line);
}

.workspace {
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.topbar {
  position: sticky;
  top: 0;
  z-index: 10;
  background: var(--glass);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  border-bottom: 1px solid var(--line);
}
.topbar-inner {
  width: 100%;
  max-width: 68rem;
  margin: 0 auto;
  padding: 1.15rem 2rem;
  display: flex;
  gap: 1rem;
  align-items: center;
  justify-content: space-between;
}
.top-left { min-width: 0; }
.title-row { display: flex; align-items: center; gap: 0.6rem; flex-wrap: wrap; }
#note { margin: 0.2rem 0 0; max-width: 44rem; }
.top-actions { display: flex; align-items: center; gap: 0.5rem; flex: none; }
.spin svg { animation: spin 0.8s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }

main {
  width: 100%;
  max-width: 68rem;
  margin: 0 auto;
  padding: 1.35rem 2rem 5.5rem;
}

#tools {
  display: flex;
  gap: 0.75rem;
  flex-wrap: wrap;
  align-items: center;
  margin-bottom: 1.15rem;
}
#filters {
  display: flex;
  flex-wrap: wrap;
  gap: 3px;
  padding: 3px;
  border-radius: 13px;
  background: var(--soft);
  border: 1px solid var(--line);
}
#filters:empty { display: none; }
#filters button {
  min-height: 34px;
  padding: 0.25rem 0.75rem;
  background: transparent;
  color: var(--muted);
  border-radius: 10px;
  font-size: 0.86rem;
}
#filters button[aria-pressed="true"] {
  background: var(--surface);
  color: var(--text);
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.14);
}
#filters button span {
  font-size: 0.74rem;
  opacity: 0.72;
  font-variant-numeric: tabular-nums;
}
.search-wrap {
  position: relative;
  margin-left: auto;
  width: min(20rem, 100%);
  display: flex;
  align-items: center;
}
.search-wrap svg {
  position: absolute;
  left: 0.8rem;
  color: var(--muted);
  pointer-events: none;
  width: 16px;
  height: 16px;
}
#search {
  padding-left: 2.3rem;
  padding-right: 2.3rem;
  background: var(--surface);
  min-height: 40px;
  font-size: 0.92rem;
}
#clear-search {
  position: absolute;
  right: 4px;
  width: 32px;
  min-height: 32px;
  padding: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
}
#clear-search:hover { background: var(--soft); color: var(--text); }

/* Overview grid */
.tiles {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 0.85rem;
}
.tiles.secondary {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}
.overview-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: 1.35rem;
  align-items: start;
}
.tile {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.15rem;
  text-align: left;
  padding: 1.05rem 1.15rem;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface);
  box-shadow: var(--shadow);
  min-height: auto;
  width: 100%;
  white-space: normal;
}
.tile:hover { background: var(--surface-2); border-color: var(--accent); }
.tile i {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  margin-bottom: 0.45rem;
  border-radius: 10px;
  background: var(--soft);
  color: var(--muted);
}
.tile b {
  font-size: 1.75rem;
  font-weight: 800;
  line-height: 1.1;
  letter-spacing: -0.025em;
  font-variant-numeric: tabular-nums;
}
.tile.hot { border-color: rgba(255, 90, 31, 0.45); background: linear-gradient(180deg, var(--tint), transparent 70%), var(--surface); }
.tile.hot i { background: var(--tint); color: var(--accent); }
.tile.hot b { color: var(--accent); }

/* Cards & lists */
.card {
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  padding: 1.2rem 1.3rem;
  margin: 0 0 0.85rem;
  box-shadow: var(--shadow);
}
.head { display: flex; gap: 0.85rem; align-items: center; }
.head > div { min-width: 0; flex: 1; }
.head > .chip { flex: none; }
.head a { display: block; overflow-wrap: anywhere; }
.title { font-weight: 650; font-size: 1.02rem; letter-spacing: -0.01em; overflow-wrap: anywhere; }
.logo { width: 48px; height: 48px; object-fit: contain; flex: none; border-radius: 12px; background: var(--soft); padding: 4px; }
.cover { width: 84px; height: 60px; object-fit: cover; flex: none; border-radius: 10px; }
.letter {
  width: 44px;
  height: 44px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 12px;
  background: var(--tint);
  color: var(--accent);
  font-weight: 800;
  text-transform: uppercase;
}
.chips { display: flex; gap: 0.4rem; flex-wrap: wrap; margin-top: 0.6rem; }
.chip {
  padding: 0 0.6rem;
  border-radius: 99px;
  background: var(--soft);
  color: var(--muted);
  font-size: 0.76rem;
  font-weight: 650;
  line-height: 1.55rem;
  white-space: nowrap;
}
.chip.ok { color: var(--ok); background: rgba(25, 164, 89, 0.14); }
.chip.warn { color: var(--warn); background: rgba(226, 138, 18, 0.14); }
.chip.bad { color: var(--danger); background: rgba(220, 38, 38, 0.14); }
.chip.blue { color: var(--blue); background: rgba(37, 99, 235, 0.13); }
.text { white-space: pre-wrap; overflow-wrap: anywhere; margin: 0.8rem 0 0; }
.results { margin-top: 0.85rem; }
.results label { font-weight: 550; margin-top: 0.65rem; }
.results .poll-row { display: flex; justify-content: space-between; gap: 0.5rem; font-size: 0.86rem; }
.results progress { display: block; width: 100%; height: 0.55rem; margin-top: 0.35rem; accent-color: var(--accent); border-radius: 99px; }
.picture { display: block; max-width: 100%; max-height: 28rem; margin: 0.85rem 0 0; border-radius: 12px; }
.shots { display: flex; gap: 0.6rem; overflow-x: auto; margin: 0.85rem 0 0; padding-bottom: 0.2rem; scroll-snap-type: x proximity; }
.shots.edit { margin-top: 0; }
.shots.edit:empty { display: none; }
.shot { position: relative; flex: none; }
.shot .icon-btn { position: absolute; top: 0.35rem; right: 0.35rem; width: 32px; min-height: 32px; border-radius: 99px; }
.shots-field { margin-bottom: 0.85rem; }
.shots-field .actions { margin: 0.5rem 0; }
.checks { display: flex; flex-wrap: wrap; gap: 0.4rem 1.2rem; margin-bottom: 0.85rem; }
.check { display: inline-flex; align-items: center; gap: 0.5rem; min-height: 42px; margin: 0; cursor: pointer; }
.check input { width: 18px; height: 18px; margin: 0; accent-color: var(--accent); }
.shots img { height: 10.5rem; max-width: none; border-radius: 12px; scroll-snap-align: start; border: 1px solid var(--line); }
.actions {
  display: flex;
  gap: 0.5rem;
  flex-wrap: wrap;
  align-items: center;
  margin-top: 1rem;
  padding-top: 0.9rem;
  border-top: 1px solid var(--line);
}
.spacer { margin-left: auto; }

.report-list { display: flex; flex-direction: column; gap: 0.45rem; margin-top: 0.75rem; }
.report-row {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem 0.75rem;
  align-items: center;
  padding: 0.55rem 0.75rem;
  border-radius: 11px;
  background: var(--surface-2);
  border: 1px solid var(--line);
  font-size: 0.85rem;
}
.report-msg { font-weight: 600; color: var(--text); }
.report-meta { color: var(--muted); }

details { margin-top: 0.8rem; }
summary { cursor: pointer; min-height: 32px; color: var(--accent); font-weight: 600; }
details.card > summary { margin: 0; }
details.card[open] > summary { margin-bottom: 0.35rem; }
.line {
  display: flex;
  gap: 0.75rem;
  align-items: center;
  justify-content: space-between;
  padding: 0.5rem 0;
  border-bottom: 1px solid var(--line);
}
.line:last-child { border-bottom: 0; }
label { display: block; margin-top: 0.85rem; font-weight: 600; font-size: 0.85rem; }
label input, label textarea, label select { margin-top: 0.35rem; font-weight: 400; font-size: 0.95rem; }
form > button { margin-top: 1.1rem; }

.list {
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--shadow);
  overflow: hidden;
}
.item {
  display: flex;
  gap: 0.85rem;
  align-items: center;
  padding: 0.75rem 1.05rem;
  border-top: 1px solid var(--line);
}
.item:first-child { border-top: 0; }
.item > div { min-width: 0; flex: 1; }
.item .title { font-size: 0.96rem; }
.item .muted, .item .title { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.item .logo, .item .letter { width: 40px; height: 40px; border-radius: 10px; }
.item > button, .item > .chip { flex: none; }
.item-actions { display: flex; gap: 0.4rem; flex: none; }
.more { display: flex; justify-content: center; margin-top: 0.9rem; }
.gallery { display: grid; grid-template-columns: repeat(auto-fill, minmax(12rem, 1fr)); gap: 0.85rem; }
.gallery .card { margin: 0; padding: 0.75rem; display: flex; flex-direction: column; gap: 0.5rem; }
.gallery img { width: 100%; aspect-ratio: 4 / 3; object-fit: cover; border-radius: 11px; }
.empty {
  padding: 2.5rem 1rem;
  text-align: center;
  color: var(--muted);
  border: 1px dashed var(--line);
  border-radius: var(--radius);
  background: var(--surface);
}

.talk { display: flex; flex-direction: column; gap: 0.5rem; max-height: 55vh; overflow-y: auto; margin: 0.9rem 0; }
.said { align-self: flex-start; max-width: 80%; padding: 0.55rem 0.8rem; border-radius: 14px; background: var(--soft); white-space: pre-wrap; overflow-wrap: anywhere; }
.said.me { align-self: flex-end; background: var(--accent); color: var(--on-accent); }
.said .when, .said .about { font-size: 0.75rem; opacity: 0.8; }
.chat-top { display: flex; justify-content: space-between; margin-bottom: 0.9rem; }
.chat-row { display: flex; align-items: center; gap: 0.8rem; width: 100%; text-align: left; font-weight: 400; }
.chat-row > div { flex: 1; min-width: 0; }
.chat-row .last { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

dialog {
  width: min(26rem, calc(100vw - 2rem));
  padding: 1.4rem;
  border: 1px solid var(--line);
  border-radius: 20px;
  background: var(--surface);
  color: var(--text);
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.55);
}
dialog::backdrop { background: rgba(0, 0, 0, 0.65); backdrop-filter: blur(4px); }
dialog p { margin: 0 0 1.25rem; font-size: 1rem; line-height: 1.45; overflow-wrap: anywhere; }
dialog div { display: flex; gap: 0.5rem; justify-content: flex-end; }

#message {
  position: fixed;
  left: 50%;
  bottom: max(1.25rem, env(safe-area-inset-bottom));
  transform: translateX(-50%);
  margin: 0;
  padding: 0.65rem 1.2rem;
  border-radius: 99px;
  background: var(--text);
  color: var(--bg);
  font-weight: 600;
  font-size: 0.9rem;
  white-space: nowrap;
  max-width: 92vw;
  overflow: hidden;
  text-overflow: ellipsis;
  box-shadow: 0 10px 28px rgba(0, 0, 0, 0.35);
  z-index: 60;
}
#message:empty { display: none; }

/* Mobile & tablet */
@media (max-width: 56rem) {
  #app { display: block; }
  .topbar { display: none; }
  #mobile-bar {
    display: flex;
    align-items: center;
    gap: 0.65rem;
    position: sticky;
    top: 0;
    z-index: 25;
    padding: max(0.65rem, env(safe-area-inset-top)) 0.85rem 0.65rem;
    background: var(--glass);
    backdrop-filter: blur(16px);
    -webkit-backdrop-filter: blur(16px);
    border-bottom: 1px solid var(--line);
  }
  #mobile-title {
    font-weight: 750;
    font-size: 1.05rem;
    min-width: 0;
    flex: 1;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  #mobile-pills {
    display: flex;
    gap: 0.4rem;
    overflow-x: auto;
    scrollbar-width: none;
    padding: 0.55rem 0.85rem;
    border-bottom: 1px solid var(--line);
    background: var(--surface);
    scroll-snap-type: x proximity;
  }
  #mobile-pills::-webkit-scrollbar { display: none; }
  #mobile-pills button {
    min-height: 34px;
    padding: 0.25rem 0.7rem;
    font-size: 0.84rem;
    border-radius: 99px;
    background: var(--soft);
    color: var(--muted);
    flex: none;
    scroll-snap-align: start;
  }
  #mobile-pills button[aria-current="page"] {
    background: var(--accent);
    color: var(--on-accent);
  }
  #mobile-pills .pill-count {
    font-size: 0.72rem;
    padding: 0 0.35rem;
    border-radius: 99px;
    background: rgba(255, 255, 255, 0.22);
    font-variant-numeric: tabular-nums;
  }

  /* Slide-out drawer on mobile */
  aside {
    position: fixed;
    left: 0;
    top: 0;
    bottom: 0;
    width: min(19rem, 84vw);
    height: 100dvh;
    transform: translateX(-105%);
    transition: transform 0.22s ease;
    box-shadow: 24px 0 64px rgba(0, 0, 0, 0.45);
  }
  body.drawer-open aside { transform: translateX(0); }
  body.drawer-open #drawer-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.55);
    backdrop-filter: blur(2px);
    z-index: 28;
  }
  .close-drawer { display: inline-flex; }

  main { padding: 1rem 0.85rem 5rem; }
  .mobile-note {
    margin: 0 0 0.9rem;
    font-size: 0.86rem;
    color: var(--muted);
  }
  .tiles { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0.65rem; }
  .tiles.secondary { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0.65rem; }
  .overview-grid { grid-template-columns: 1fr; gap: 0.85rem; }
  .tile { padding: 0.9rem; }
  .tile b { font-size: 1.45rem; }
  .card { padding: 1rem; border-radius: 15px; }
  .item { padding: 0.7rem 0.85rem; flex-wrap: wrap; }
  .item-actions { width: 100%; justify-content: flex-end; }
  #tools { gap: 0.55rem; }
  #filters { width: 100%; overflow-x: auto; flex-wrap: nowrap; scrollbar-width: none; }
  #filters::-webkit-scrollbar { display: none; }
  #filters button { flex: none; }
  .search-wrap { width: 100%; margin-left: 0; }
  .spacer { display: none; }
  .actions button, .actions .button { flex: 1 1 auto; }
}
@media (prefers-reduced-motion: reduce) {
  * { transition: none !important; animation: none !important; }
}
</style>

<div id="signin-wrap">
  <section id="signin">
    <img class="mark" src="${LOGO}" alt="">
    <h1>Handset</h1>
    <p class="muted">Enter your owner key.</p>
    <div class="key-field">
      <input id="key" type="password" autocomplete="current-password" aria-label="Owner key" placeholder="Owner token">
      <button type="button" class="key-toggle" id="toggle-key" aria-label="Show owner key" title="Show owner key"></button>
    </div>
    <p id="auth-error" hidden></p>
    <button class="main" id="enter">Open</button>
  </section>
</div>

<div id="app" hidden>
  <div id="drawer-backdrop"></div>
  <aside aria-label="Dashboard navigation">
    <div class="brand">
      <img class="mark" src="${LOGO}" alt="">
      <div>
        <div class="brand-name">Handset</div>
        <div class="brand-sub">Owner console</div>
      </div>
      <button type="button" class="icon-btn close-drawer" id="close-drawer" aria-label="Close navigation"></button>
    </div>
    <nav id="tabs" aria-label="Sections"></nav>
    <div class="foot">
      <button type="button" id="theme-btn">Theme: Auto</button>
      <a class="button" href="/write" id="write-link">Write a blog</a>
      <button type="button" id="signout">Sign out</button>
    </div>
  </aside>

  <div class="workspace">
    <div id="mobile-bar">
      <button type="button" class="icon-btn" id="open-drawer" aria-label="Open menu"></button>
      <img class="mark" src="${LOGO}" alt="" style="width:28px;height:28px;border-radius:8px">
      <div id="mobile-title">Overview</div>
      <button type="button" class="icon-btn" id="mobile-refresh" aria-label="Refresh"></button>
    </div>
    <div id="mobile-pills" role="navigation" aria-label="Quick sections"></div>

    <header class="topbar">
      <div class="topbar-inner">
        <div class="top-left">
          <div class="title-row">
            <h1 id="title"></h1>
            <span id="section-count" class="chip blue" hidden></span>
          </div>
          <p id="note" class="muted"></p>
        </div>
        <div class="top-actions">
          <button type="button" id="refresh">Refresh</button>
        </div>
      </div>
    </header>

    <main>
      <p id="mobile-note" class="mobile-note" hidden></p>
      <div id="tools">
        <div id="filters" role="group" aria-label="Show"></div>
        <div class="search-wrap">
          <span id="search-icon" style="display:contents"></span>
          <input id="search" type="search" placeholder="Search" aria-label="Search this section">
          <button type="button" id="clear-search" hidden aria-label="Clear search">&times;</button>
        </div>
      </div>
      <div id="view"></div>
    </main>
  </div>
</div>

<dialog id="confirm" aria-labelledby="question">
  <p id="question"></p>
  <div><button type="button" id="no">Cancel</button><button type="button" id="yes">Confirm</button></div>
</dialog>
<p id="message" role="status"></p>
`;

// Runs in the browser. Anything people typed is only ever placed with textContent.
const script = `
const $ = (id) => document.getElementById(id);
const CATEGORIES = ["utility","media","productivity","music","customization","privacy","social","reading","development","anime","manga","health","education","browsers"];
const MODERATOR = "Moderators publish blogs without review. They can also approve, edit or delete anyone's blogs and delete anyone's comments.";
const ICONS = {
  menu: "M4 7h16M4 12h16M4 17h16",
  close: "M6 6l12 12M18 6L6 18",
  refresh: "M21 12a9 9 0 10-2.64 6.36M21 4v6h-6",
  search: "M11 19a8 8 0 100-16 8 8 0 000 16zM21 21l-4.35-4.35",
  eye: "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7zM12 15a3 3 0 100-6 3 3 0 000 6z",
  eyeOff: "M3 3l18 18M10.6 10.6a2 2 0 002.8 2.8M9.9 5.1A10.4 10.4 0 0112 5c6.5 0 10 7 10 7a18 18 0 01-4 4.8M6.6 6.6A18 18 0 002 12s3.5 7 10 7c1.4 0 2.7-.3 3.9-.8",
  theme: "M12 3a9 9 0 109 9c0-.5-.05-.9-.13-1.35A6.5 6.5 0 0113.35 3.13C12.9 3.05 12.5 3 12 3z",
  write: "M12 20h9M16.5 3.5a2.12 2.12 0 013 3L7 19l-4 1 1-4z",
  signout: "M9 21H5a2 2 0 01-2-2V5a2 2 0 012-2h4M16 17l5-5-5-5M21 12H9"
};

let key = sessionStorage.getItem("key") || "";
let data = null;
let tab = "overview";
let filter = "";
let timer = 0;
let themeMode = localStorage.getItem("handset_admin_theme") || "auto";

function applyTheme(mode) {
  themeMode = ["auto", "dark", "light"].includes(mode) ? mode : "auto";
  localStorage.setItem("handset_admin_theme", themeMode);
  if (themeMode === "auto") document.documentElement.removeAttribute("data-theme");
  else document.documentElement.setAttribute("data-theme", themeMode);
  const label = "Theme: " + themeMode[0].toUpperCase() + themeMode.slice(1);
  if ($("theme-btn")) $("theme-btn").replaceChildren(icon(ICONS.theme), label);
}

// Stays up while something is happening, then clears itself.
const say = (text) => {
  clearTimeout(timer);
  $("message").textContent = text;
  if (text && !text.endsWith("...")) timer = setTimeout(() => { $("message").textContent = ""; }, 4000);
};

function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.flat().filter((child) => child !== null && child !== false && child !== undefined));
  return node;
}

function icon(path) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  const shape = document.createElementNS("http://www.w3.org/2000/svg", "path");
  for (const [name, value] of Object.entries({ viewBox: "0 0 24 24", fill: "none", stroke: "currentColor", "stroke-width": "1.9", "stroke-linecap": "round", "stroke-linejoin": "round", "aria-hidden": "true" })) svg.setAttribute(name, value);
  shape.setAttribute("d", path);
  svg.append(shape);
  return svg;
}

function setDrawer(open) {
  document.body.classList.toggle("drawer-open", open);
}

async function api(method, path, body) {
  const response = await fetch(path, {
    method,
    headers: { authorization: "Bearer " + key, "content-type": "application/json" },
    body: body && JSON.stringify(body),
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    if (response.status === 401) signOut();
    throw new Error(result.error || "Something went wrong");
  }
  return result;
}

async function load() {
  data = await api("GET", "/admin/data");
  sessionStorage.setItem("key", key);
  $("auth-error").hidden = true;
  $("signin-wrap").hidden = true;
  $("app").hidden = false;
  draw();
}

function signOut() {
  key = "";
  data = null;
  sessionStorage.removeItem("key");
  setDrawer(false);
  $("view").replaceChildren();
  $("signin-wrap").hidden = false;
  $("app").hidden = true;
}

function ask(question) {
  const box = $("confirm");
  $("question").textContent = question;
  $("yes").className = /^(Delete|Block|Remove|Hide)/.test(question) ? "solid-danger" : "main";
  box.returnValue = "";
  box.showModal();
  return new Promise((resolve) => { box.onclose = () => resolve(box.returnValue === "yes"); });
}

async function act(change, question) {
  if (question && !(await ask(question))) return false;
  say("Saving...");
  try {
    await api("POST", "/admin/action", change);
    await load();
    say("Done");
    return true;
  } catch (error) {
    say(error.message);
    return false;
  }
}

const button = (label, change, question, look) =>
  el("button", { type: "button", textContent: label, className: look ?? (question ? "danger" : ""), onclick: () => act(change, question) });

const day = (ms) => new Date(ms).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
const chip = (text, tone) => el("span", { className: "chip " + (tone || ""), textContent: text });
const chips = (...items) => el("div", { className: "chips" }, ...items);
const actions = (...items) => el("div", { className: "actions" }, ...items);
const letter = (name) => el("span", { className: "letter", textContent: (name || "?").slice(0, 1) });
const heading = (lead, title, under, end) => el("div", { className: "head" }, lead, el("div", {}, el("div", { className: "title", textContent: title }), under), end);
const card = (...children) => el("article", { className: "card" }, ...children);
const plural = (number, word) => number + " " + word + (number === 1 ? "" : "s");
// The app's icon, or its first letter when there is none or it fails to load.
function logo(app) {
  if (!app.icon) return letter(app.name);
  // Repositories serve SVG as plain text, which an img cannot show.
  const src = app.icon.toLowerCase().endsWith(".svg") ? "https://wsrv.nl/?output=png&w=96&url=" + encodeURIComponent(app.icon) : app.icon;
  const image = el("img", { className: "logo", src, alt: "", loading: "lazy" });
  image.onerror = () => image.replaceWith(letter(app.name));
  return image;
}
const fold = (title, ...content) => el("details", {}, el("summary", { textContent: title }), ...content);
const panel = (title, content) => el("details", { className: "card" }, el("summary", { textContent: title }), content);
const matches = (item) => JSON.stringify(item).toLowerCase().includes($("search").value.trim().toLowerCase());
const listOf = (items, drawFn, empty) => {
  const shown = items.filter(matches).map(drawFn);
  return shown.length ? shown : [el("div", { className: "empty", textContent: $("search").value.trim() ? "Nothing matches your search." : empty })];
};

function field(formNode, name, label, value = "", tag = "input", type = "text") {
  const input = el(tag, { name, value });
  if (tag === "input") input.type = type;
  formNode.append(el("label", {}, label, input));
  return input;
}

function choice(formNode, name, label, options, value) {
  const select = el("select", { name }, ...options.map(([option, words]) => el("option", { value: option, textContent: words })));
  if (value) select.value = value;
  formNode.append(el("label", {}, label, select));
  return select;
}

// Shrinks a picture and keeps it on the server. Gives back its link.
async function uploadPicture(file, longest) {
  const picture = await createImageBitmap(file).catch(() => { throw new Error("That file isn't a PNG, JPEG or WebP picture"); });
  const scale = Math.min(1, longest / Math.max(picture.width, picture.height));
  const canvas = el("canvas", { width: Math.round(picture.width * scale), height: Math.round(picture.height * scale) });
  canvas.getContext("2d").drawImage(picture, 0, 0, canvas.width, canvas.height);
  // Safari has no WebP encoder and falls back to PNG here by itself.
  const small = await new Promise((done) => canvas.toBlob(done, "image/webp", 0.88));
  const response = await fetch("/admin/image", { method: "POST", headers: { authorization: "Bearer " + key }, body: small });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(result.error || "The upload failed. Try again.");
  return result.url;
}

const picturesIn = (transfer) => [...transfer.files].filter((file) => file.type.startsWith("image/"));
const filePicker = (many, use) => {
  const picker = el("input", { type: "file", accept: "image/png,image/jpeg,image/webp", multiple: many, hidden: true });
  picker.onchange = () => { use([...picker.files]); picker.value = ""; };
  return picker;
};

// What was copied last: pictures, or else the links in the copied text.
async function copied() {
  let items;
  try {
    items = await navigator.clipboard.read();
  } catch {
    throw new Error("The browser didn't allow it. Click here and press Ctrl+V instead.");
  }
  const files = [];
  let links = [];
  for (const item of items) {
    const type = item.types.find((name) => name.startsWith("image/"));
    if (type) files.push(await item.getType(type));
    else if (item.types.includes("text/plain")) links = (await (await item.getType("text/plain")).text()).split(/\\s+/).filter((word) => word.startsWith("https://"));
  }
  if (!files.length && !links.length) throw new Error("Nothing to paste. Copy a picture first.");
  return { files, links };
}

// An icon can be a link, a picked file, a pasted picture or one dropped here.
function iconField(formNode, value, { name = "icon", label = "Icon (optional)", longest = 512, changed = () => {} } = {}) {
  const input = el("input", { name, value, type: "text", inputMode: "url", placeholder: "Paste a link or a picture" });
  const preview = el("span", { className: "icon-preview" });
  const note = el("span", { className: "muted", role: "status", textContent: "PNG, JPEG or WebP" });
  const show = () => preview.replaceChildren(logo({ name: formNode.elements?.name?.value || (name === "icon" ? "" : "+"), icon: input.value.trim() }));
  const upload = async ([file]) => {
    if (!file) return;
    note.textContent = "Uploading...";
    try {
      input.value = await uploadPicture(file, longest);
      note.textContent = "Uploaded. Save to keep it.";
      show();
      changed();
    } catch (error) {
      note.textContent = error.message;
    }
  };
  const paste = async () => {
    try {
      const { files, links } = await copied();
      if (files.length) return upload(files);
      input.value = links[0];
      note.textContent = "Link pasted. Save to keep it.";
      show();
      changed();
    } catch (error) {
      note.textContent = error.message;
      input.focus();
    }
  };
  const picker = filePicker(false, upload);
  input.onchange = () => { show(); changed(); };
  const box = el("div", { className: "icon-field" },
    preview,
    el("div", {}, input, el("div", { className: "actions" },
      el("button", { type: "button", textContent: "Paste picture", onclick: paste }),
      el("button", { type: "button", textContent: "Upload", onclick: () => picker.click() }), note)),
    picker);
  box.onpaste = (event) => {
    const files = picturesIn(event.clipboardData);
    // Elsewhere in the form a pasted picture becomes a screenshot.
    if (files.length) { event.preventDefault(); event.stopPropagation(); upload(files); }
  };
  box.ondragover = (event) => event.preventDefault();
  box.ondrop = (event) => { if (event.dataTransfer.files.length) { event.preventDefault(); upload([...event.dataTransfer.files]); } };
  formNode.append(el("label", { htmlFor: "" }, label), box);
  input.setAttribute("aria-label", name === "icon" ? "Icon link" : "Picture link");
  show();
  return Object.assign(input, { refresh: show });
}

const MOST_SHOTS = 6;

// Screenshots as pictures. Each can be pasted, dropped, uploaded or added by its link.
function shotsField(formNode, start) {
  let list = start;
  const value = el("input", { type: "hidden", name: "screenshots" });
  const strip = el("div", { className: "shots edit" });
  const note = el("span", { className: "muted", role: "status" });
  const show = () => {
    value.value = list.join("\\n");
    strip.replaceChildren(...list.map((src, i) => {
      const remove = el("button", { type: "button", className: "icon-btn", onclick: () => set(list.filter((other) => other !== src)) }, icon(ICONS.close));
      remove.setAttribute("aria-label", "Remove screenshot " + (i + 1));
      return el("div", { className: "shot" }, el("img", { src, alt: "Screenshot " + (i + 1) }), remove);
    }));
    note.textContent = list.length ? list.length + " of " + MOST_SHOTS : "Copy a screenshot, then press Ctrl+V anywhere in this form";
  };
  const set = (next) => { list = [...new Set(next)].slice(0, MOST_SHOTS); show(); };
  const upload = async (files) => {
    const room = MOST_SHOTS - list.length;
    if (room <= 0) { note.textContent = "That's all " + MOST_SHOTS + ". Remove one first."; return; }
    for (const [i, file] of files.slice(0, room).entries()) {
      note.textContent = "Uploading " + (i + 1) + " of " + Math.min(files.length, room) + "...";
      try {
        set([...list, await uploadPicture(file, 1600)]);
      } catch (error) {
        note.textContent = error.message;
        return;
      }
    }
  };
  const paste = async () => {
    try {
      const { files, links } = await copied();
      if (files.length) await upload(files);
      else set([...list, ...links]);
    } catch (error) {
      note.textContent = error.message;
    }
  };
  const picker = filePicker(true, upload);
  const link = el("input", { type: "url", placeholder: "Or paste a picture's link and press Enter" });
  link.setAttribute("aria-label", "Screenshot link");
  const addLink = () => { if (link.value.startsWith("https://")) set([...list, ...link.value.trim().split(/\\s+/)]); link.value = ""; };
  link.onkeydown = (event) => { if (event.key === "Enter") { event.preventDefault(); addLink(); } };
  link.onchange = addLink;
  formNode.append(el("label", { htmlFor: "" }, "Screenshots (optional)"), el("div", { className: "shots-field" }, value, strip,
    el("div", { className: "actions" },
      el("button", { type: "button", textContent: "Paste picture", onclick: paste }),
      el("button", { type: "button", textContent: "Upload", onclick: () => picker.click() }), note),
    link, picker));
  formNode.addEventListener("paste", (event) => {
    const files = picturesIn(event.clipboardData);
    if (files.length) { event.preventDefault(); upload(files); }
  });
  formNode.addEventListener("dragover", (event) => event.preventDefault());
  formNode.addEventListener("drop", (event) => {
    const files = event.defaultPrevented ? [] : picturesIn(event.dataTransfer);
    if (files.length) { event.preventDefault(); upload(files); }
  });
  show();
  return { set };
}

const SYSTEM_NAMES = { windows: "Windows", mac: "Mac", linux: "Linux" };
const pcOf = (app) => JSON.parse(app.pc || "[]");
const planName = (plan) => data.plans.find((item) => item.key === plan)?.name ?? plan;

// What the store found out by itself. Changing it here keeps the change.
function factFields(formNode, app) {
  const box = (name, words, checked) => el("label", { className: "check" }, el("input", { type: "checkbox", name, checked }), words);
  formNode.append(
    el("label", { htmlFor: "" }, "Also runs on"),
    el("div", { className: "checks" }, box("tv", "TV", !!app.tv), ...Object.entries(SYSTEM_NAMES).map(([system, words]) => box(system, words, pcOf(app).includes(system)))),
  );
  choice(formNode, "plan", "Paid plan it replaces (shows the amount saved)", [["", "None"], ...data.plans.map(({ key, name }) => [key, name])], app.plan || "");
}
const withFacts = (values) => ({ ...values, pc: Object.keys(SYSTEM_NAMES).filter((system) => values[system]) });

function form(label, fill, submit) {
  const node = el("form");
  fill(node);
  node.append(el("button", { type: "submit", className: "main", textContent: label }));
  node.onsubmit = (event) => { event.preventDefault(); submit(Object.fromEntries(new FormData(node))); };
  return node;
}

function appForm(label, app, submit, withLink) {
  return form(label, (node) => {
    const urlInput = withLink ? field(node, "url", "Project link (GitHub, GitLab, Codeberg or F-Droid)", "", "input", "url") : null;
    if (urlInput) urlInput.required = true;
    const nameInput = field(node, "name", "Name", app.name);
    nameInput.required = true;
    const pkgInput = field(node, "packageName", "Package name, such as org.example.app (optional)", app.package_name);
    const descInput = field(node, "description", "Description", app.description, "textarea");
    const iconInput = iconField(node, app.icon || "");
    let shotList = [];
    try { shotList = JSON.parse(app.screenshots || "[]"); } catch {}
    const shots = shotsField(node, shotList);
    if (!withLink) factFields(node, app);
    const categories = app.category && !CATEGORIES.includes(app.category.toLowerCase()) ? [...CATEGORIES, app.category.toLowerCase()] : CATEGORIES;
    choice(node, "category", "Category", categories.map((name) => [name, name[0].toUpperCase() + name.slice(1)]), (app.category || "utility").toLowerCase());
    const fetchBtn = el("button", { type: "button", textContent: "Fetch details & screenshots" });
    fetchBtn.onclick = async () => {
      const targetUrl = urlInput ? urlInput.value.trim() : (app.url || "");
      if (!targetUrl) { say("Paste a project link first"); return; }
      fetchBtn.disabled = true;
      say("Fetching details...");
      try {
        const res = await api("POST", "/admin/action", { action: "request.preview", url: targetUrl, packageName: pkgInput.value.trim() });
        const p = res.preview || {};
        if (p.name && !nameInput.value.trim()) nameInput.value = p.name;
        if (p.packageName && !pkgInput.value.trim()) pkgInput.value = p.packageName;
        if (p.description && !descInput.value.trim()) descInput.value = p.description;
        // The owner's face is what older versions sent when they found no icon.
        const old = iconInput.value.trim();
        const face = old.includes("avatars.githubusercontent.com") || (old.startsWith("https://github.com/") && old.split("/").length === 4);
        if (p.icon && (!old || face)) { iconInput.value = p.icon; iconInput.refresh(); }
        if (Array.isArray(p.screenshots) && p.screenshots.length) shots.set(p.screenshots);
        say(p.screenshots && p.screenshots.length ? "Fetched " + p.screenshots.length + " screenshots" : "Details loaded (no screenshots found on host)");
      } catch (error) {
        say(error.message);
      } finally {
        fetchBtn.disabled = false;
      }
    };
    node.append(fetchBtn);
  }, submit);
}

const STATUS = { pending: ["Waiting", "warn"], approved: ["Accepted", "ok"], rejected: ["Turned down", ""], blocked: ["Blocked", "bad"] };

function requestCard(app) {
  const id = app.id;
  const shots = JSON.parse(app.screenshots);
  const [status, tone] = STATUS[app.status] || [app.status, ""];
  return card(
    heading(
      logo(app),
      app.name,
      el("a", { className: "muted", href: app.url, textContent: app.url.replace("https://", ""), target: "_blank", rel: "noopener noreferrer" }),
      chip(status, tone),
    ),
    chips(
      chip(app.category),
      chip(plural(app.votes, "vote"), app.votes ? "blue" : ""),
      app.reports ? chip(plural(app.reports, "report"), "bad") : null,
      app.tv ? chip("TV", "blue") : null,
      pcOf(app).length ? chip(pcOf(app).map((system) => SYSTEM_NAMES[system]).join(", "), "blue") : null,
      app.plan ? chip("Saves " + planName(app.plan), "ok") : null,
      chip(day(app.created_at)),
    ),
    app.description ? el("p", { className: "text", textContent: app.description }) : null,
    app.note ? el("p", { className: "text muted", textContent: "Note to you: " + app.note }) : null,
    shots.length ? el("div", { className: "shots" }, shots.map((src) => el("img", { src, alt: "Screenshot", loading: "lazy" }))) : null,
    app.comments.length
      ? fold(
          app.comments.length + (app.comments.length === 1 ? " comment" : " comments"),
          app.comments.map((comment) =>
            el("div", { className: "line" },
              el("span", { textContent: comment.author + ": " + comment.body }),
              button("Delete", { action: "comment.delete", id: comment.id }, "Delete this comment?"))),
        )
      : null,
    fold("Edit details", appForm("Save", app, (values) => act({ action: "request.edit", id, ...withFacts(values) }))),
    actions(
      app.status !== "approved" ? button("Accept", { action: "request.approve", id }, "", "main") : null,
      app.status === "pending" ? button("Turn down", { action: "request.reject", id }) : null,
      app.status !== "pending" ? button("Back to waiting", { action: "request.reopen", id }) : null,
      button("Check again", { action: "request.read", id }),
      app.reports ? button("Clear reports", { action: "request.clearReports", id }) : null,
      el("span", { className: "spacer" }),
      app.status !== "blocked" ? button("Block", { action: "request.block", id }, "Block " + app.name + "? Nobody can suggest it again.") : null,
      button("Delete", { action: "request.delete", id }, "Delete " + app.name + " and its votes?"),
    ),
  );
}

// A blog's text with its picture lines shown as pictures.
function postText(bodyText) {
  const picture = /!\\[([^\\]]*)\\]\\((https?:\\/\\/[^\\s)]+)\\)/g;
  const nodes = [];
  let done = 0;
  for (const found of bodyText.matchAll(picture)) {
    const words = bodyText.slice(done, found.index).trim();
    if (words) nodes.push(el("p", { className: "text", textContent: words }));
    nodes.push(el("img", { className: "picture", src: found[2], alt: found[1] || "Picture", loading: "lazy" }));
    done = found.index + found[0].length;
  }
  const rest = bodyText.slice(done).trim();
  if (rest) nodes.push(el("p", { className: "text", textContent: rest }));
  return nodes;
}

const stars = (number) => el("span", { className: "stars", role: "img", ariaLabel: plural(number, "star"), textContent: "★".repeat(number) + "☆".repeat(5 - number) });

function reviewCard(review) {
  const id = review.id;
  const hidden = review.status !== "shown";
  return card(
    heading(letter(review.author), review.app_id, el("div", { className: "muted", textContent: (review.author || "No account") + " · " + day(review.created_at) }), stars(review.stars)),
    chips(
      hidden ? chip("Hidden", "bad") : review.reports >= 3 ? chip("Hidden by reports", "bad") : null,
      review.reports ? chip(plural(review.reports, "report"), "warn") : null,
      review.version ? chip("v" + review.version) : null,
    ),
    review.body ? el("p", { className: "text", textContent: review.body }) : null,
    review.reply ? el("p", { className: "text muted", textContent: "Developer: " + review.reply }) : null,
    actions(
      hidden || review.reports ? button(hidden ? "Show again" : "Keep and clear reports", { action: "review.show", id }, "", "main") : null,
      hidden ? null : button("Hide", { action: "review.hide", id }, "Hide this review from every phone?"),
      button("Delete", { action: "review.delete", id }, "Delete this review?"),
    ),
  );
}

const POST = { pending: ["Waiting", "warn"], approved: ["Published", "ok"], rejected: ["Not published", ""] };

function postCard(post) {
  const id = post.id;
  const [status, tone] = POST[post.status] || [post.status, ""];
  const cover = postText(post.body).find((node) => node.tagName === "IMG");
  if (cover) cover.className = "cover";
  return card(
    heading(letter(post.author), post.title, el("div", { className: "muted", textContent: "by " + post.author + " · " + day(post.created_at) }), cover),
    chips(chip(status, tone), chip(plural(post.likes, "like"), post.likes ? "blue" : "")),
    fold("Read", postText(post.body)),
    actions(
      post.status !== "approved" ? button("Publish", { action: "post.approve", id }, "", "main") : null,
      post.status !== "rejected" ? button(post.status === "approved" ? "Take down" : "Turn down", { action: "post.reject", id }) : null,
      post.status === "approved" ? el("a", { className: "button", href: "/p/" + id, textContent: "Open page", target: "_blank" }) : null,
      el("span", { className: "spacer" }),
      button("Delete", { action: "post.delete", id }, "Delete the post " + post.title + "?"),
    ),
  );
}

function userCard(user) {
  const id = user.id;
  const who = user.username;
  return card(
    heading(letter(who), who, el("div", { className: "muted", textContent: plural(user.posts, "blog") + " · joined " + day(user.created_at) }),
      user.banned ? chip("Blocked", "bad") : user.trusted ? chip("Moderator", "blue") : null),
    actions(
      user.banned ? null : user.trusted
        ? button("Remove moderator", { action: "user.untrust", username: who })
        : button("Make moderator", { action: "user.trust", username: who }, "Make " + who + " a moderator? " + MODERATOR, ""),
      user.banned
        ? button("Unblock", { action: "user.unban", id })
        : button("Block", { action: "user.ban", id }, "Block " + who + "? They are signed out and their posts are taken down."),
      el("span", { className: "spacer" }),
      button("Delete account", { action: "user.delete", id }, "Delete " + who + " with all their posts, cards and pictures? This cannot be undone."),
    ),
  );
}

// The store name is reserved, so this is the only place its account is made.
function ownerAccount() {
  return panel("Your sunraku account", form("Set password", (node) => {
    const input = field(node, "password", "Password (8 characters or more). Creates the account, or changes its password.", "", "input", "password");
    input.required = true;
    input.minLength = 8;
    input.autocomplete = "new-password";
  }, (values) => act({ action: "owner.account", ...values }, "Set this password for sunraku? Anyone signed in as sunraku is signed out.")));
}

const savePrompts = (prompts, question) => act({ action: "prompts.save", prompts }, question);
// Private talks. Kept apart from the rest of the page, so new messages arrive without losing what is being typed.
let openChat = "";
const drafts = {};
const unanswered = (chat) => chat.messages.filter((m) => !m.from_dev && !m.seen).length;
const clock = (ms) => new Date(ms).toLocaleString(undefined, { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });

function chats() {
  const byPerson = new Map();
  for (const m of data.chats) {
    if (!byPerson.has(m.voter)) byPerson.set(m.voter, { voter: m.voter, messages: [] });
    byPerson.get(m.voter).messages.push(m);
  }
  return [...byPerson.values()].map((chat) => ({
    ...chat,
    name: chat.messages[0].username || "Phone " + chat.voter.slice(0, 6),
    phone: chat.messages.findLast((m) => m.phone)?.phone || "",
  })).sort((a, b) => b.messages.at(-1).id - a.messages.at(-1).id);
}

async function newChats() {
  const seen = data.chats.at(-1)?.id || 0;
  const { chats: fresh } = await api("GET", "/admin/chats?after=" + seen);
  const known = new Set(data.chats.map((m) => m.id));
  const added = fresh.filter((m) => !known.has(m.id));
  if (!added.length) return;
  data.chats.push(...added);
  // A half-written message to everyone would be lost by drawing the page again.
  if (![...$("view").querySelectorAll("form input, form textarea")].some((input) => input.value)) draw();
}

function markSeen(chat) {
  if (!unanswered(chat)) return;
  const last = chat.messages.at(-1).id;
  chat.messages.forEach((m) => { m.seen = 1; });
  api("POST", "/admin/action", { action: "chat.seen", to: chat.voter, id: last }).catch((error) => say(error.message));
}

function chatView(chat) {
  const box = el("textarea", { id: "reply", rows: 3, maxLength: 2000, placeholder: "Write back", value: drafts[chat.voter] || "" });
  box.setAttribute("aria-label", "Write back to " + chat.name);
  box.oninput = () => { drafts[chat.voter] = box.value; };
  const send = el("button", { type: "button", className: "main", textContent: "Send" });
  send.onclick = async () => {
    const words = box.value.trim();
    if (!words) return;
    send.disabled = true;
    try {
      await api("POST", "/admin/action", { action: "chat.send", to: chat.voter, body: words });
      drafts[chat.voter] = "";
      box.value = "";
      await newChats();
    } catch (error) { say(error.message); }
    send.disabled = false;
  };
  return [
    el("div", { className: "chat-top" },
      el("button", { type: "button", textContent: "All chats", onclick: () => { openChat = ""; draw(); } }),
      button("Delete chat", { action: "chat.delete", to: chat.voter }, "Delete the chat with " + chat.name + "? It also disappears from their phone.")),
    card(
      heading(letter(chat.name), chat.name, el("div", { className: "muted", textContent: chat.phone })),
      el("div", { className: "talk", id: "talk" }, chat.messages.map((m) => el("div", { className: "said" + (m.from_dev ? " me" : "") },
        m.about ? el("div", { className: "about", textContent: "About: " + m.about }) : null,
        el("div", { textContent: m.body }),
        el("div", { className: "when", textContent: clock(m.created_at) })))),
      box,
      actions(send)),
  ];
}

function chatsView() {
  const all = chats();
  const open = all.find((chat) => chat.voter === openChat);
  if (open) return chatView(open);
  const everyone = form("Send to everyone", (node) => {
    field(node, "title", "Title").required = true;
    field(node, "body", "Message", "", "textarea");
  }, (values) => savePrompts([...data.prompts, { type: "announcement", priority: "normal", ...values }], "Send \\"" + values.title + "\\" to everyone's Devs messages?"));
  const one = form("Send", (node) => {
    field(node, "username", "Account name").required = true;
    field(node, "body", "Message", "", "textarea").required = true;
  }, (values) => act({ action: "chat.send", ...values }));
  return [
    panel("Message everyone", everyone),
    panel("Message one account", one),
    ...listOf(all, (chat) => {
      const last = chat.messages.at(-1);
      const waiting = unanswered(chat);
      return el("button", { type: "button", className: "card chat-row", onclick: () => { openChat = chat.voter; draw(); } },
        letter(chat.name),
        el("div", {},
          el("div", { className: "title", textContent: chat.name }),
          el("div", { className: "muted last", textContent: (last.from_dev ? "You: " : "") + last.body })),
        waiting ? chip(waiting + " new", "blue") : el("span", { className: "muted", textContent: clock(last.created_at) }));
    }, "Nobody has written yet."),
  ];
}

// Only while someone is looking at the chats.
setInterval(() => { if (data && tab === "chats" && !document.hidden) newChats().catch(() => {}); }, 10000);

const KINDS = { announcement: "Announcement", poll: "Poll", feedback: "Ask for feedback" };
const WHERE = { important: "Pop up on screens", normal: "No pop-up: Devs messages, or behind the bell for a poll" };
const LAYOUTS = { badge: "Words only", top: "Picture on top, words under it", picture: "Only the picture and buttons" };
const PLACES = ${JSON.stringify(PLACES)};
const COLORS = ${JSON.stringify(COLORS)};
// The colours of the app's cards (Tokens.kt), with black or white words on them.
const PAINT = { money: ["#1fd86b", "#141414"], give: ["#e3205b", "#fff"], share: ["#1cc4f7", "#141414"], clean: ["#ff7d1f", "#141414"], screen: ["#1463ff", "#fff"], fresh: ["#ffcc1a", "#141414"], plain: ["#17cdb6", "#141414"] };

// The announcement being changed, or null for a new one.
let editing = null;
const appWords = (id) => ((apps || []).find((app) => app.id === id)?.name || id) + " (" + id + ")";
const appIn = (words) => (words.match(/\\(([^()]+)\\)\\s*$/) || [0, words.trim()])[1];
// Older ones have one button with a web link.
const buttonsOf = (prompt) => prompt.buttons?.length ? prompt.buttons : prompt.ctaUrl ? [{ label: prompt.ctaLabel || "Open", to: prompt.ctaUrl }] : [];

// One button: its words, and where it leads.
function buttonRow(start, changed, remove) {
  const words = el("input", { value: start.label, maxLength: 40, placeholder: "Words on the button" });
  words.setAttribute("aria-label", "Words on the button");
  const where = el("select", {},
    el("option", { value: "", textContent: "Where does it lead?" }),
    el("optgroup", { label: "In the app" }, ...Object.entries(PLACES).map(([name, title]) => el("option", { value: "place:" + name, textContent: title }))),
    el("optgroup", { label: "Somewhere else" },
      el("option", { value: "app", textContent: "An app's page..." }),
      el("option", { value: "web", textContent: "A web page..." }),
      el("option", { value: "close", textContent: "Nowhere, just close" })));
  where.setAttribute("aria-label", "Where the button leads");
  const more = el("input", { hidden: true });
  const [isApp, isWeb] = [start.to.startsWith("app:"), start.to.startsWith("https://")];
  where.value = isApp ? "app" : isWeb ? "web" : start.to;
  more.value = isApp ? appWords(start.to.slice(4)) : isWeb ? start.to : "";
  const show = () => {
    more.hidden = where.value !== "app" && where.value !== "web";
    more.placeholder = where.value === "app" ? "Type the app's name" : "https://";
    more.setAttribute("aria-label", where.value === "app" ? "App" : "Web link");
    if (where.value === "app") { more.setAttribute("list", "all-apps"); fillApps(); } else more.removeAttribute("list");
  };
  where.onchange = () => { more.value = ""; show(); changed(); };
  show();
  const row = el("div", { className: "button-row" }, words, el("button", { type: "button", className: "danger", textContent: "Remove", onclick: remove }), where, more);
  row.read = () => ({
    label: words.value.trim(),
    to: where.value === "app" ? (more.value.trim() ? "app:" + appIn(more.value) : "") : where.value === "web" ? more.value.trim() : where.value,
  });
  return row;
}

// The store list, for choosing an app by name.
async function fillApps() {
  if (!apps) await loadApps();
  $("all-apps")?.replaceChildren(...(apps || []).map((app) => el("option", { value: app.name + " (" + app.id + ")" })));
}

// Roughly what a phone shows.
function phonePreview(prompt) {
  const [paint, ink] = PAINT[prompt.color] || ["var(--accent)", "#fff"];
  const look = "background:" + paint + ";color:" + ink;
  const poll = prompt.type === "poll";
  const pictured = prompt.picture && prompt.layout !== "badge";
  const only = pictured && prompt.layout === "picture";
  const close = prompt.closeLabel || (poll || prompt.buttons.length ? "Not now" : "Got it");
  const main = prompt.buttons.filter((button) => button.label);
  return el("div", { className: "phone" }, el("div", { className: "pop" },
    pictured ? el("img", { src: prompt.picture, alt: "" }) : el("span", { className: "pop-badge", style: look }, icon(sections.prompts.icon)),
    only ? null : el("small", { textContent: prompt.label || (poll ? "Poll" : "Announcement") }),
    only ? null : el("b", { textContent: prompt.title || "Title" }),
    only || !prompt.body ? null : el("p", { textContent: prompt.body }),
    poll ? prompt.options.map((option) => el("span", { className: "pop-choice", textContent: option })) : null,
    poll ? el("span", { className: "pop-button", style: look, textContent: "Send vote" }) : null,
    main.map((button, i) => el("span", { className: "pop-button", style: i || poll ? "" : look, textContent: button.label })),
    main.length || poll ? (main.some((button) => button.to === "close") ? null : el("span", { className: "pop-close", textContent: close }))
      : el("span", { className: "pop-button", style: look, textContent: close })));
}

function promptForm() {
  const start = editing || { type: "announcement", priority: "important", options: [], layout: "badge", repeat: "" };
  const rows = el("div");
  const preview = el("div", { className: "preview" });
  let node;
  const read = () => {
    const values = Object.fromEntries(new FormData(node));
    return {
      ...values,
      title: values.title.trim(),
      picture: values.picture.trim(),
      options: values.options.split("\\n").map((line) => line.trim()).filter(Boolean),
      buttons: [...rows.children].map((row) => row.read()),
      newcomers: values.newcomers === "on",
      paused: values.paused === "on",
      ctaLabel: "",
      ctaUrl: "",
    };
  };
  const changed = () => {
    const now = read();
    const feedback = now.type === "feedback";
    node.elements.options.parentNode.hidden = now.type !== "poll";
    // Asking for feedback has a window of its own, and always pops up.
    node.elements.priority.parentNode.hidden = feedback;
    for (const part of node.querySelectorAll(".design")) part.hidden = feedback;
    preview.hidden = feedback || now.priority !== "important";
    add.hidden = rows.children.length >= 3;
    preview.replaceChildren(phonePreview(now));
  };
  const addRow = (button) => {
    const row = buttonRow(button, () => changed(), () => { row.remove(); changed(); });
    rows.append(row);
  };
  const add = el("button", { type: "button", textContent: "Add a button", onclick: () => { addRow({ label: "", to: "" }); changed(); } });
  const tick = (to, name, label, on) => {
    to.append(el("label", { className: "tick" }, el("input", { type: "checkbox", name, checked: Boolean(on) }), label));
  };
  node = form(editing ? "Save changes" : "Save and send", (to) => {
    choice(to, "type", "Kind", Object.entries(KINDS), start.type);
    choice(to, "priority", "Where it shows", Object.entries(WHERE), start.priority);
    Object.assign(field(to, "title", "Title", start.title || ""), { required: true, maxLength: 120 });
    field(to, "body", "Message", start.body || "", "textarea").maxLength = 1000;
    field(to, "options", "Poll choices, one per line", start.options.join("\\n"), "textarea");

    const looks = el("div", { className: "design" }, el("h2", { textContent: "Look" }));
    iconField(looks, start.picture || "", { name: "picture", label: "Picture (optional)", longest: 1200, changed: () => {
      // A picture that was just added is meant to be seen.
      if (node.elements.picture.value && node.elements.layout.value === "badge") node.elements.layout.value = "top";
      changed();
    } });
    choice(looks, "layout", "Layout", Object.entries(LAYOUTS), start.layout);
    choice(looks, "color", "Colour", [["", "The app's own"], ...Object.entries(COLORS)], start.color);
    field(looks, "label", "Small words above the title (empty: Announcement)", start.label || "").maxLength = 30;

    buttonsOf(start).forEach(addRow);
    const pressed = el("div", { className: "design" }, el("h2", { textContent: "Buttons" }), rows, add);
    field(pressed, "closeLabel", "Words on the close button (empty: Not now, or Got it)", start.closeLabel || "").maxLength = 30;

    const when = el("div");
    field(when, "startsAt", "First day (empty: now)", start.startsAt || "", "input", "date");
    field(when, "expiresAt", "Last day (empty: no end)", start.expiresAt || "", "input", "date");
    choice(when, "repeat", "How often", [["", "Once"], ["daily", "Once a day, until a button is pressed"]], start.repeat);
    Object.assign(field(when, "minLaunches", "From which opening of the app (never before the third)", start.minLaunches || 3, "input", "number"), { min: 3, max: 1000 });
    choice(when, "minVersionCode", "Who gets it", [["0", "Every version that can show it"], ["14", "Only 2.0.5 and newer"]], String(start.minVersionCode || 0));
    tick(when, "newcomers", "Also show it to people who install Handset later", start.newcomers);
    tick(when, "paused", "Keep it as a draft that nobody sees", start.paused);
    to.append(el("datalist", { id: "all-apps" }), looks, pressed, fold("When, and who gets it", when));
  }, () => {
    const values = { ...editing, ...read() };
    const question = values.paused ? "" : editing ? "Save the changes to \\"" + values.title + "\\"?" : "Send \\"" + values.title + "\\" to phones?";
    const list = editing ? data.prompts.map((other) => (other.id === editing.id ? values : other)) : [...data.prompts, values];
    return savePrompts(list, question).then((saved) => { if (saved && editing) { editing = null; draw(); } });
  });
  node.addEventListener("input", changed);
  node.addEventListener("change", changed);
  if (editing) node.append(el("button", { type: "button", textContent: "Cancel", onclick: () => { editing = null; draw(); } }));
  changed();
  const box = panel(editing ? "Change: " + editing.title : "New announcement", el("div", { className: "editor" }, node, preview));
  box.open = Boolean(editing);
  return box;
}

// Each choice of a poll with how many picked it.
function results(prompt) {
  const votes = data.tallies.filter((row) => row.prompt_id === prompt.id);
  const totalVotes = votes.reduce((sum, row) => sum + row.total, 0);
  return el("div", { className: "results" },
    el("div", { className: "muted", textContent: totalVotes + (totalVotes === 1 ? " vote" : " votes") }),
    ...prompt.options.map((option) => {
      const picked = votes.find((row) => row.choice === option)?.total || 0;
      const pct = totalVotes ? Math.round((picked / totalVotes) * 100) : 0;
      return el("label", {},
        el("div", { className: "poll-row" },
          el("span", { textContent: option }),
          el("span", { className: "muted", textContent: picked + " (" + pct + "%)" })),
        el("progress", { max: totalVotes || 1, value: picked }));
    }),
  );
}

// Changing the date on a card saves it, so a poll can be closed or kept open longer.
function lastDay(prompt) {
  const input = el("input", { type: "date", value: prompt.expiresAt || "" });
  input.onchange = () => savePrompts(data.prompts.map((other) => (other.id === prompt.id ? { ...other, expiresAt: input.value } : other)));
  return el("label", {}, "Last day it shows", input);
}

const today = () => new Date().toLocaleDateString("sv");

const promptCard = (prompt) => card(
  heading(null, prompt.title, null, chip(KINDS[prompt.type] || prompt.type, "blue")),
  chips(
    prompt.paused ? chip("Draft, nobody sees it", "warn") : prompt.startsAt > today() ? chip("Starts " + prompt.startsAt, "blue") : null,
    prompt.type === "feedback" || prompt.priority === "important" ? chip(prompt.repeat ? "Pops up every day" : "Pops up", "warn") : chip(prompt.type === "poll" ? "Behind the bell" : "Devs messages"),
    prompt.createdAt && !prompt.paused ? chip("Sent " + prompt.createdAt) : null,
    prompt.expiresAt ? chip(prompt.expiresAt < today() ? "Ended " + prompt.expiresAt : "Until " + prompt.expiresAt, prompt.expiresAt < today() ? "warn" : "") : null,
  ),
  prompt.body ? el("p", { className: "text", textContent: prompt.body }) : null,
  prompt.picture ? el("img", { className: "prompt-picture", src: prompt.picture, alt: "", loading: "lazy" }) : null,
  prompt.type === "poll" ? results(prompt) : null,
  buttonsOf(prompt).length ? chips(buttonsOf(prompt).map(({ label, to }) => chip(label + ": " + (PLACES[to.replace("place:", "")] || (to.startsWith("app:") ? appWords(to.slice(4)) : to === "close" ? "closes" : to))))) : null,
  lastDay(prompt),
  actions(
    el("button", { type: "button", textContent: "Edit", onclick: () => { editing = prompt; draw(); scrollTo({ top: 0, behavior: "smooth" }); } }),
    el("button", { type: "button", textContent: prompt.paused ? "Send it now" : "Stop showing it", onclick: () => savePrompts(
      data.prompts.map((other) => (other.id === prompt.id ? { ...other, paused: !prompt.paused } : other)), prompt.paused ? "Send " + prompt.title + " to phones?" : "") }),
    // A new id, so phones that have seen it take it for a new one. A poll keeps its votes instead.
    prompt.type === "poll" || prompt.paused ? null : el("button", { type: "button", textContent: "Show again to everyone", onclick: () => savePrompts(
      [...data.prompts.filter((other) => other.id !== prompt.id), { ...prompt, id: "" }], "Show " + prompt.title + " again to everyone who has seen it?") }),
    el("button", {
    type: "button",
    textContent: "Remove",
    className: "danger",
    onclick: () => savePrompts(data.prompts.filter((other) => other.id !== prompt.id), "Remove " + prompt.title + "?"),
  })),
);

// The store list is large, so it is only asked for when Hidden apps is opened.
let apps = null;
let appsError = "";
let appsLoading = false;
let shownApps = 40;

async function loadApps() {
  if (appsLoading) return;
  appsLoading = true;
  try { apps = (await api("GET", "/admin/apps")).apps; } catch (error) { appsError = error.message; }
  appsLoading = false;
  if (data && tab === "hidden") draw();
}

// Every store app, marked when hidden, plus hidden entries that are no longer in the list.
function appRows() {
  const { blockedAppIds: ids, blockedPackages: packages } = data.controls;
  const listed = (apps || []).map((app) => ({ ...app, hidden: ids.includes(app.id) || packages.includes(app.package) }));
  const unknown = [
    ...ids.filter((id) => !listed.some((app) => app.id === id)).map((id) => ({ id, name: id })),
    ...packages.filter((name) => !listed.some((app) => app.package === name)).map((name) => ({ package: name, name })),
  ];
  return [...unknown.map((app) => ({ ...app, hidden: true })), ...listed];
}

const saveHidden = (next, question) => act({ action: "controls.save", ...data.controls, ...next }, question);

function appRow(app) {
  const { blockedAppIds: ids, blockedPackages: packages } = data.controls;
  return el("div", { className: "item" },
    logo(app),
    el("div", {},
      el("div", { className: "title", textContent: app.name }),
      el("div", { className: "muted", textContent: [app.author, app.category?.toLowerCase(), app.package].filter(Boolean).join(" · ") })),
    app.hidden
      ? el("button", { type: "button", textContent: "Show again", onclick: () => saveHidden({
          blockedAppIds: ids.filter((id) => id !== app.id),
          blockedPackages: packages.filter((name) => name !== app.package),
        }) })
      : el("button", { type: "button", className: "danger", textContent: "Hide", onclick: () => saveHidden({ blockedAppIds: [...ids, app.id] }, "Hide " + app.name + " from every phone?") }),
  );
}

function hiddenApps(rows) {
  if (!apps && !appsError) {
    loadApps();
    return [el("div", { className: "empty", textContent: "Loading the store list..." })];
  }
  const words = $("search").value.trim().toLowerCase();
  const found = rows.filter((app) => [app.name, app.author, app.id, app.package].join(" ").toLowerCase().includes(words));
  const manual = panel("Hide by package name", form("Hide it", (node) => field(node, "value", "Package name, such as org.example.app").required = true, ({ value }) => {
    const name = value.trim();
    if (name) saveHidden({ blockedPackages: [...data.controls.blockedPackages, name] }, "Hide " + name + " from every phone?");
  }));
  return [
    appsError ? card(el("div", { textContent: appsError }), el("button", { type: "button", textContent: "Try again", onclick: () => { appsError = ""; draw(); } })) : null,
    found.length
      ? el("div", { className: "list" }, found.slice(0, shownApps).map(appRow))
      : el("div", { className: "empty", textContent: words ? "No app matches your search." : filter === "hidden" ? "No app is hidden." : "No apps to show." }),
    found.length > shownApps
      ? el("div", { className: "more" }, el("button", { type: "button", textContent: "Show more (" + (found.length - shownApps) + " left)", onclick: () => { shownApps += 80; draw(); } }))
      : null,
    manual,
  ].filter(Boolean);
}

const count = (items, test) => items.filter(test).length;
const waitingApps = () => count(data.requests, (r) => r.status === "pending");
const waitingPosts = () => count(data.posts, (p) => p.status === "pending");
// One entry per reported app, newest report first.
function brokenApps() {
  const byApp = new Map();
  for (const report of data.messages.filter((m) => m.kind === "broken")) {
    if (!byApp.has(report.prompt_id)) byApp.set(report.prompt_id, []);
    byApp.get(report.prompt_id).push(report);
  }
  return [...byApp].map(([id, reports]) => ({ id, reports }));
}
const feedback = () => data.messages.filter((m) => m.kind !== "broken");
const total = (items, keyName) => items.reduce((sum, item) => sum + item[keyName], 0);

function overview() {
  const tile = (label, value, section, show, hot) => el("button", {
    type: "button",
    className: "tile" + (hot && value ? " hot" : ""),
    onclick: () => go(section, show),
  }, el("i", {}, icon(sections[section].icon)), el("b", { textContent: value }), el("span", { className: "muted", textContent: label }));

  const row = (lead, title, under, ...buttons) => el("div", { className: "item" },
    lead,
    el("div", {}, el("div", { className: "title", textContent: title }), el("div", { className: "muted", textContent: under })),
    el("div", { className: "item-actions" }, ...buttons));

  const waiting = [
    ...data.requests.filter((r) => r.status === "pending").slice(0, 5).map((r) => row(logo(r), r.name, "App request · " + plural(r.votes, "vote"),
      el("button", { type: "button", textContent: "Open", onclick: () => go("requests", "pending") }),
      button("Accept", { action: "request.approve", id: r.id }, "", "main"))),
    ...data.posts.filter((p) => p.status === "pending").slice(0, 5).map((p) => row(letter(p.author), p.title, "Blog by " + p.author,
      el("button", { type: "button", textContent: "Read", onclick: () => go("posts", "pending") }),
      button("Publish", { action: "post.approve", id: p.id }, "", "main"))),
  ];
  const liked = data.posts.filter((p) => p.likes).sort((a, b) => b.likes - a.likes).slice(0, 5);

  return [
    el("div", { className: "tiles" },
      tile("Apps waiting", waitingApps(), "requests", "pending", true),
      tile("Blogs waiting", waitingPosts(), "posts", "pending", true),
      tile("Broken apps", brokenApps().length, "broken", "", true),
      tile("Reported apps", count(data.requests, (r) => r.reports > 0), "requests", "reported", true),
    ),
    el("div", { className: "overview-grid" },
      el("section", {},
        el("h2", { textContent: "Waiting for you" }),
        waiting.length ? el("div", { className: "list" }, waiting) : el("div", { className: "empty", textContent: "You're all caught up." }),
        liked.length ? el("h2", { textContent: "Most liked blogs" }) : null,
        liked.length ? el("div", { className: "list" }, liked.map((p) => row(letter(p.author), p.title, "by " + p.author, chip(plural(p.likes, "like"), "blue")))) : null,
      ),
      el("section", {},
        el("h2", { textContent: "So far" }),
        el("div", { className: "tiles secondary" },
          tile("Accepted apps", count(data.requests, (r) => r.status === "approved"), "requests", "approved"),
          tile("Published blogs", count(data.posts, (p) => p.status === "approved"), "posts", "approved"),
          tile("Blog likes", total(data.posts, "likes"), "posts", "approved"),
          tile("Accounts", data.users.length, "users"),
          tile("Feedback", feedback().length, "messages"),
          tile("Pictures MB", (total(data.pictures, "size") / 1048576).toFixed(1), "pictures"),
        ),
      ),
    ),
  ];
}

// Each section: where it sits in the menu, what it says, its filters and what it lists.
const sections = {
  overview: { name: "Overview", short: "Overview", icon: "M3 11l9-8 9 8M5 10v10h14V10", note: "Pending queues and store health at a glance.", view: overview },
  requests: {
    group: "Review", name: "App requests", short: "Requests", icon: "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM16.5 13v7M13 16.5h7",
    note: "Apps people want in the store. Accepted apps appear on phones at the next refresh.",
    badge: waitingApps,
    filters: [["pending", "Waiting"], ["reported", "Reported"], ["approved", "Accepted"], ["rejected", "Turned down"], ["blocked", "Blocked"]],
    of: (r, show) => (show === "reported" ? r.reports > 0 : r.status === show),
    items: () => data.requests,
    view: (shown) => [
      panel("Add an app yourself", appForm("Add", {}, (values) => act({ action: "request.add", ...values }), true)),
      ...listOf(shown, requestCard, "Nothing here."),
    ],
  },
  broken: {
    group: "Review", name: "Broken apps", short: "Broken", icon: "M12 4l9 16H3zM12 10v4M12 17v.5",
    note: "Apps phones could not download or install. Fixed gives points to people who reported it while signed in.",
    badge: () => brokenApps().length,
    view: () => listOf(brokenApps(), ({ id, reports }) => card(
      heading(null, id, null, chip(plural(reports.length, "report"), "bad")),
      el("div", { className: "report-list" },
        reports.slice(0, 6).map((r) => el("div", { className: "report-row" },
          el("span", { className: "report-msg", textContent: r.message || "Error" }),
          el("span", { className: "report-meta", textContent: [r.device_model, r.android_sdk ? "SDK " + r.android_sdk : "", r.app_version ? "v" + r.app_version : "", day(r.created_at)].filter(Boolean).join(" · ") }),
        )),
      ),
      actions(
        button("Fixed, thank them", { action: "broken.fixed", id }, "", "main"),
        button("Clear reports", { action: "broken.clear", id }, "Remove the reports for " + id + " without thanking anyone?")),
    ), "No app has been reported."),
  },
  posts: {
    group: "Review", name: "Blogs", short: "Blogs", icon: "M5 3h10l4 4v14H5zM9 12h6M9 16h6M9 8h3",
    note: "Blogs from accounts that are not moderators wait here until you publish them.",
    badge: waitingPosts,
    filters: [["pending", "Waiting"], ["approved", "Published"], ["rejected", "Not published"]],
    of: (p, show) => p.status === show,
    items: () => data.posts,
    view: (shown) => listOf(shown, postCard, "Nothing here."),
  },
  reviews: {
    group: "Review", name: "Reviews", short: "Reviews", icon: "M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.9-5.2-2.8-5.2 2.8 1-5.9L3.5 9.7l5.9-.8z",
    note: "Reviews show up on phones by themselves. Three reports from different networks hide one until you decide.",
    badge: () => count(data.reviews, (r) => r.status === "shown" && r.reports > 0),
    filters: [["all", "All"], ["reported", "Reported"], ["hidden", "Hidden"]],
    of: (r, show) => show === "all" || (show === "hidden" ? r.status !== "shown" : r.status === "shown" && r.reports > 0),
    items: () => data.reviews,
    view: (shown) => [
      panel("This week's goal: " + plural(data.goal.target, "review"), form("Save", (node) => {
        const input = field(node, "target", "Reviews to reach together each week", data.goal.target, "input", "number");
        input.min = 1;
        input.required = true;
      }, (values) => act({ action: "goal.save", ...values }))),
      ...listOf(shown, reviewCard, "No reviews here."),
    ],
  },
  developers: {
    group: "People", name: "Developers", short: "Developers", icon: "M8 7l-5 5 5 5M16 7l5 5-5 5M14 4l-4 16",
    note: "Accounts that proved they make an app, by putting a code in their project.",
    view: () => [...data.edits.filter(matches).map((edit) => {
      const now = JSON.parse(edit.details);
      return card(
        heading(logo(now), now.name, el("span", { className: "muted", textContent: "Page changed by " + (edit.author || "a deleted account") + ", " + day(edit.updated_at) })),
        el("p", { className: "text", textContent: now.description }),
        now.screenshots.length ? el("div", { className: "shots" }, now.screenshots.map((src) => el("img", { src, alt: "Screenshot", loading: "lazy" }))) : null,
        actions(button("Undo changes", { action: "edit.delete", id: edit.app_id }, "Remove the developer's changes from " + now.name + "?")),
      );
    }), ...listOf(data.claims, (c) => card(
      heading(letter(c.author), c.name, el("a", { className: "muted", href: c.url, textContent: c.url.replace("https://", ""), target: "_blank", rel: "noopener noreferrer" }), chip(c.verified_at ? "Confirmed" : "Not confirmed", c.verified_at ? "ok" : "warn")),
      chips(chip("by " + c.author)),
    ), "No developers yet.")],
  },
  users: {
    group: "People", name: "Accounts", short: "Accounts", icon: "M12 12a4 4 0 100-8 4 4 0 000 8zM4 21a8 8 0 0116 0",
    note: MODERATOR,
    filters: [["all", "Everyone"], ["trusted", "Moderators"], ["banned", "Blocked"]],
    of: (u, show) => show === "all" || !!u[show],
    items: () => data.users,
    view: (shown) => [ownerAccount(), ...listOf(shown, userCard, "No accounts here.")],
  },
  chats: {
    group: "People", name: "Devs messages", short: "Chats", icon: "M4 5h16v11H9l-5 4zM8 9h8M8 12h5",
    note: "Private chats with people, and messages to everyone that they can answer.",
    badge: () => count(chats(), unanswered),
    view: chatsView,
  },
  messages: {
    group: "People", name: "Feedback", short: "Feedback", icon: "M4 5h16v11H9l-5 4z",
    note: "Feedback sent from phones. Poll answers are on each poll under Announcements.",
    view: () => listOf(feedback(), (m) => card(
      el("p", { className: "text", style: "margin:0", textContent: m.message }),
      chips([data.prompts.find((p) => p.id === m.prompt_id)?.title, m.app_version, m.device_model, day(m.created_at)].filter(Boolean).map((text) => chip(text))),
      actions(button("Delete", { action: "message.delete", id: m.id }, "Delete this message?")),
    ), "No messages yet."),
  },
  prompts: {
    group: "Store", name: "Announcements", short: "Notices", icon: "M4 10v4h3l8 5V5l-8 5zM18 9a4 4 0 010 6",
    note: "Messages, pop-ups and polls sent to every phone.",
    view: () => [promptForm(), ...listOf([...data.prompts].reverse(), promptCard, "Nothing is being shown.")],
  },
  hidden: {
    group: "Store", name: "Hidden apps", short: "Hidden", icon: "M3 3l18 18M10.6 6.2A9 9 0 0121 12a13 13 0 01-2.4 3M6.5 7.5A13 13 0 003 12a9 9 0 0012.5 5",
    note: "Hidden apps leave every phone the next time the store opens.",
    filters: [["store", "In the store"], ["hidden", "Hidden"]],
    of: (app, show) => app.hidden === (show === "hidden"),
    items: () => appRows(),
    view: hiddenApps,
  },
  pictures: {
    group: "Uploads", name: "Pictures", short: "Pictures", icon: "M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15 9h.01",
    note: "Pictures people added to their blogs.",
    view: () => {
      const shown = listOf(data.pictures, (p) => card(
        el("img", { src: "/img/" + p.id, alt: "Uploaded picture", loading: "lazy" }),
        el("div", { className: "muted", textContent: p.author + " · " + Math.round(p.size / 1024) + " KB · " + day(p.created_at) }),
        button("Delete", { action: "picture.delete", id: p.id }, "Delete this picture? Posts that use it will show a gap."),
      ), "No pictures yet.");
      return shown[0].className === "empty" ? shown : [el("div", { className: "gallery" }, shown)];
    },
  },
  cards: {
    group: "Uploads", name: "Share cards", short: "Cards", icon: "M5 4h14v16H5zM9 9h6M9 13h6",
    note: "Lists of apps people shared as a link.",
    view: () => listOf(data.cards, (c) => card(
      heading(letter(c.author), c.title, chips(chip("by " + c.author), chip(day(c.created_at)))),
      actions(
        el("a", { className: "button", href: "/c/" + c.id, textContent: "Open", target: "_blank" }),
        button("Delete", { action: "card.delete", id: c.id }, "Delete the card " + c.title + "?")),
    ), "No share cards yet."),
  },
};

function go(name, show) {
  tab = name;
  openChat = "";
  filter = show || "";
  shownApps = 40;
  $("search").value = "";
  $("clear-search").hidden = true;
  setDrawer(false);
  say("");
  draw();
  scrollTo(0, 0);
}

function draw() {
  // Before the menu, so its count leaves out what is about to be on screen.
  const reading = tab === "chats" && chats().find((chat) => chat.voter === openChat);
  if (reading) markSeen(reading);
  const menu = [];
  const pills = [];
  let group = "";
  for (const [name, section] of Object.entries(sections)) {
    if (section.group && section.group !== group) menu.push(el("div", { className: "group", textContent: (group = section.group) }));
    const waiting = section.badge ? section.badge() : 0;
    const item = el("button", { type: "button", onclick: () => go(name) },
      icon(section.icon),
      section.name,
      waiting ? el("span", { className: "badge", textContent: waiting }) : null);
    if (name === tab) item.setAttribute("aria-current", "page");
    menu.push(item);

    const pill = el("button", { type: "button", onclick: () => go(name) },
      section.short || section.name,
      waiting ? el("span", { className: "pill-count", textContent: waiting }) : null);
    if (name === tab) pill.setAttribute("aria-current", "page");
    pills.push(pill);
  }
  $("tabs").replaceChildren(...menu);
  $("mobile-pills").replaceChildren(...pills);
  $("mobile-pills").querySelector("[aria-current]")?.scrollIntoView({ block: "nearest", inline: "center" });

  const section = sections[tab];
  $("title").textContent = section.name;
  $("mobile-title").textContent = section.name;
  $("note").textContent = section.note || "";
  $("mobile-note").textContent = section.note || "";
  $("mobile-note").hidden = !section.note;
  $("tools").hidden = tab === "overview" || !!reading;
  $("clear-search").hidden = !$("search").value;

  if (section.filters && !filter) filter = section.filters[0][0];
  $("filters").replaceChildren(...(section.filters || []).map(([show, words]) => {
    const size = count(section.items(), (item) => section.of(item, show));
    const item = el("button", { type: "button", onclick: () => { filter = show; shownApps = 40; draw(); } }, words, el("span", { textContent: size }));
    item.setAttribute("aria-pressed", show === filter);
    return item;
  }));

  const itemsForView = section.filters ? section.items().filter((item) => section.of(item, filter)) : undefined;
  const countChip = $("section-count");
  if (itemsForView && tab !== "hidden") {
    countChip.hidden = false;
    countChip.textContent = String(itemsForView.length);
  } else if (tab === "broken") {
    countChip.hidden = false;
    countChip.textContent = String(brokenApps().length);
  } else {
    countChip.hidden = true;
  }

  const typing = document.activeElement?.id === "reply" ? document.activeElement.selectionStart : -1;
  $("view").replaceChildren(...section.view(itemsForView));
  if (typing >= 0 && $("reply")) { $("reply").focus(); $("reply").setSelectionRange(typing, typing); }
  if ($("talk")) $("talk").scrollTop = $("talk").scrollHeight;
}

async function doRefresh(btn) {
  apps = null;
  appsError = "";
  btn?.classList.add("spin");
  say("Refreshing...");
  try {
    await load();
    say("Up to date");
  } catch (error) {
    say(error.message);
  } finally {
    btn?.classList.remove("spin");
  }
}

const openDashboard = async () => {
  say("");
  $("auth-error").hidden = true;
  try {
    await load();
  } catch (error) {
    $("auth-error").textContent = error.message;
    $("auth-error").hidden = false;
  }
};

// Static UI icons & handlers
$("toggle-key").replaceChildren(icon(ICONS.eye));
$("toggle-key").onclick = () => {
  const input = $("key");
  const show = input.type === "password";
  input.type = show ? "text" : "password";
  $("toggle-key").replaceChildren(icon(show ? ICONS.eyeOff : ICONS.eye));
  $("toggle-key").setAttribute("aria-label", show ? "Hide owner key" : "Show owner key");
};
$("open-drawer").replaceChildren(icon(ICONS.menu));
$("close-drawer").replaceChildren(icon(ICONS.close));
$("refresh").replaceChildren(icon(ICONS.refresh), "Refresh");
$("mobile-refresh").replaceChildren(icon(ICONS.refresh));
$("write-link").replaceChildren(icon(ICONS.write), "Write a blog");
$("signout").replaceChildren(icon(ICONS.signout), "Sign out");
$("search-icon").replaceChildren(icon(ICONS.search));
applyTheme(themeMode);

$("theme-btn").onclick = () => {
  const order = ["auto", "dark", "light"];
  applyTheme(order[(order.indexOf(themeMode) + 1) % order.length]);
};
$("open-drawer").onclick = () => setDrawer(true);
$("close-drawer").onclick = () => setDrawer(false);
$("drawer-backdrop").onclick = () => setDrawer(false);
$("enter").onclick = () => { key = $("key").value.trim(); $("key").value = ""; openDashboard(); };
$("key").onkeydown = (event) => { if (event.key === "Enter") $("enter").click(); };
$("signout").onclick = signOut;
$("no").onclick = () => $("confirm").close("no");
$("yes").onclick = () => $("confirm").close("yes");
$("refresh").onclick = () => doRefresh($("refresh"));
$("mobile-refresh").onclick = () => doRefresh($("mobile-refresh"));
$("search").oninput = () => { shownApps = 40; draw(); };
$("clear-search").onclick = () => { $("search").value = ""; shownApps = 40; draw(); $("search").focus(); };
window.addEventListener("keydown", (event) => {
  if (event.key === "Escape") setDrawer(false);
  if (event.key === "/" && !$("app").hidden && !$("tools").hidden && document.activeElement.tagName !== "INPUT" && document.activeElement.tagName !== "TEXTAREA") {
    event.preventDefault();
    $("search").focus();
  }
});
if (key) openDashboard();
`;

export const dashboardPage = () => page("Dashboard", body, script);
