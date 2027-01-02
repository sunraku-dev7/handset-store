"""Draws the pictures of README.md. Run: python3 .github/readme/make.py (needs fonttools and Pillow).

GitHub shows an SVG as a picture: its CSS animations run, but fonts, scripts and other files do not load.
So every letter is drawn as a shape, and screenshots go into separate WebP files.
"""
from pathlib import Path

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from PIL import Image, ImageDraw

OUT = Path(__file__).parent
ROOT = OUT.parents[1]
FONTS = ROOT / "app/src/main/res/font"
SHOTS = ROOT / "fastlane/metadata/android/en-US/images/phoneScreenshots"

# The card colours of the app, from ui/theme/Tokens.kt.
GREEN, PINK, SKY, ORANGE, BLUE, YELLOW, LIME = "#1FD86B", "#E3205B", "#1CC4F7", "#FF7D1F", "#1463FF", "#FFCC1A", "#C8F031"
BLACK, WHITE, GREY = "#000000", "#FFFFFF", "#6B7280"

# Paid plan, what it costs in a year (app/src/main/assets/prices.json), and a free app from the store.
RECEIPT = [
    ("YouTube Premium", 159.99, "YouTube Morphe"),
    ("Spotify Premium", 155.88, "BitChord"),
    ("Chess.com Diamond", 119.99, "Lichess"),
    ("YNAB", 109.00, "My Expenses"),
    ("Strava", 79.99, "FitoTrack"),
]


class Face:
    def __init__(self, file, weight):
        self.font = instantiateVariableFont(TTFont(FONTS / file), {"wght": weight})
        self.glyphs, self.cmap = self.font.getGlyphSet(), self.font.getBestCmap()
        self.em = self.font["head"].unitsPerEm

    def width(self, text, size, track=0.0):
        return sum(self.glyphs[self.cmap[ord(c)]].width * size / self.em + track * size for c in text)

    def draw(self, text, x, y, size, fill, anchor="start", track=0.0, extra=""):
        x -= {"start": 0, "middle": 0.5, "end": 1}[anchor] * self.width(text, size, track)
        scale, out = size / self.em, []
        for c in text:
            glyph = self.glyphs[self.cmap[ord(c)]]
            pen = SVGPathPen(self.glyphs, ntos=lambda n: f"{n:.1f}".rstrip("0").rstrip("."))
            glyph.draw(TransformPen(pen, (scale, 0, 0, -scale, x, y)))
            out.append(pen.getCommands())
            x += glyph.width * scale + track * size
        return f'<path fill="{fill}" {extra} d="{"".join(out)}"/>'


BOLD, TEXT, MONO, MONO_BOLD = (Face("plus_jakarta_var.ttf", 600), Face("plus_jakarta_var.ttf", 500),
                               Face("jetbrains_mono_var.ttf", 500), Face("jetbrains_mono_var.ttf", 700))


def lines(face, text, x, y, size, fill, lead=1.45, **more):
    return "".join(face.draw(line, x, y + i * size * lead, size, fill, **more) for i, line in enumerate(text.split("\n")))


def svg(name, width, height, body, style="", title=""):
    css = f"<style>{style}@media (prefers-reduced-motion:reduce){{*{{animation:none!important}}}}</style>" if style else ""
    (OUT / name).write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" height="{height}" role="img">'
        f"<title>{title}</title>{css}{body}</svg>\n")


def rect(x, y, w, h, r, fill, extra=""):
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{fill}" {extra}/>'


def mark(x, y, size, tile=BLUE, ink=WHITE):
    """The three tiles of the app icon."""
    s = size / 512
    tiles = "".join(f'<rect x="{cx - 59}" y="{cy - 59}" width="118" height="118" rx="24" transform="rotate(45 {cx} {cy})" fill="{ink}"/>'
                    for cx, cy in ((256, 200), (170, 312), (342, 312)))
    return f'<g transform="translate({x} {y}) scale({s})"><rect width="512" height="512" rx="120" fill="{tile}"/>{tiles}</g>'


# ---- the receipt: it prints, then every paid plan is crossed out and the total falls to zero ----

CYCLE = 13  # seconds, most of it standing still so that the page stays calm
ease = "cubic-bezier(.2,.8,.2,1)"


def receipt(x, top, scale, phone=True):
    """Comes out of a phone whose lower edge is at [top], or out of a plain slot where a phone does not fit."""
    w, left, right = 300, 22, 278
    bottom = 92 + len(RECEIPT) * 47 + 104
    teeth = "".join(f"L{w - 10 * i - 5} {bottom + 7}L{w - 10 * i - 10} {bottom}" for i in range(w // 10))
    out = [f'<path d="M0 -40H{w}V{bottom}{teeth}Z" fill="#fff"/>',
           MONO_BOLD.draw("What you pay in a year", w / 2, 50, 15, BLACK, "middle"),
           f'<path d="M{left} 68H{right}" stroke="#000" stroke-width="1.5" stroke-dasharray="5 4"/>']
    css, total = [], sum(price for _, price, _ in RECEIPT)

    def appear(cls, at):
        css.append(f"@keyframes {cls}{{0%,{at}%{{opacity:0;transform:translateX(-8px)}}{at + 3}%,100%{{opacity:1;transform:none}}}}"
                   f".{cls}{{animation:{cls} {CYCLE}s {ease} infinite}}")

    for i, (plan, price, free) in enumerate(RECEIPT):
        y, at = 98 + i * 47, 22 + i * 6
        out.append(MONO.draw(plan, left, y, 13, BLACK) + MONO.draw(f"${price:.2f}", right, y, 13, BLACK, "end"))
        out.append(f'<path class="c{i}" d="M{left - 4} {y - 4.5}H{right + 4}" stroke="{PINK}" stroke-width="2.5" pathLength="1" stroke-dasharray="1"/>')
        css.append(f"@keyframes c{i}{{0%,{at}%{{stroke-dashoffset:1}}{at + 3}%,100%{{stroke-dashoffset:0}}}}"
                   f".c{i}{{animation:c{i} {CYCLE}s {ease} infinite}}")
        out.append(f'<g class="f{i}">' + MONO_BOLD.draw(free, left, y + 18, 13, "#08743A") + MONO_BOLD.draw("$0.00", right, y + 18, 13, "#08743A", "end") + "</g>")
        appear(f"f{i}", at + 2)
    y = 92 + len(RECEIPT) * 47
    out.append(f'<path d="M{left} {y}H{right}" stroke="#000" stroke-width="1.5" stroke-dasharray="5 4"/>')
    out.append(MONO_BOLD.draw("Total", left, y + 34, 18, BLACK))
    out.append('<g class="old">' + MONO_BOLD.draw(f"${total:.2f}", right, y + 34, 18, BLACK, "end") + "</g>")
    out.append('<g class="new">' + MONO_BOLD.draw("$0.00", right, y + 42, 32, "#08743A", "end") + "</g>")
    out.append(MONO.draw("US prices, December 2026", w / 2, y + 78, 11, GREY, "middle"))
    last = 22 + len(RECEIPT) * 6 + 2
    css.append(f"@keyframes old{{0%,{last}%{{opacity:1}}{last + 1}%,100%{{opacity:0}}}}.old{{opacity:0;animation:old {CYCLE}s linear infinite}}")
    css.append(f"@keyframes new{{0%,{last + 1}%{{opacity:0;transform:scale(1.25)}}{last + 4}%,100%{{opacity:1;transform:none}}}}"
               f".new{{transform-origin:{right}px {y + 30}px;animation:new {CYCLE}s {ease} infinite}}")
    drop = bottom + 20
    css.append(f"@keyframes print{{0%{{transform:translateY(-{drop}px);animation-timing-function:steps(14)}}16%,97%{{transform:none;animation-timing-function:ease-in}}"
               f"100%{{transform:translateY({drop + 60}px)}}}}.paper{{animation:print {CYCLE}s infinite}}")
    body = (f'<clipPath id="slot"><rect x="-20" y="0" width="{w + 40}" height="900"/></clipPath>'
            f'<g transform="translate({x} {top}) scale({scale})"><g clip-path="url(#slot)"><g class="paper">{"".join(out)}</g></g>'
            + (f'<rect x="-34" y="-900" width="{w + 68}" height="912" rx="46" fill="#000"/>'
               f'<rect x="{w / 2 - 50}" y="-12" width="100" height="5" rx="2.5" fill="#fff" opacity=".55"/>' if phone else
               rect(-20, -8, w + 40, 16, 8, BLACK)) + "</g>")
    return body, "".join(css)


def hero():
    title = "Stop paying for apps. Handset finds free apps that can replace the ones you pay for."
    say = "Handset finds free apps that can replace\nthe ones you pay for, and keeps them\nup to date."
    paper, css = receipt(540, 64, 1)
    svg("hero.svg", 900, 560, '<clipPath id="p"><rect width="900" height="560" rx="32"/></clipPath><g clip-path="url(#p)">'
        + rect(0, 0, 900, 560, 0, GREEN) + mark(48, 44, 44) + BOLD.draw("Handset Store", 106, 74, 22, BLACK)
        + lines(BOLD, "Stop\npaying\nfor apps.", 44, 196, 94, BLACK, lead=1.0, track=-0.045)
        + lines(TEXT, say, 48, 446, 20, BLACK) + paper + "</g>", css, title)
    paper, css = receipt(50, 322, 1, phone=False)
    svg("hero-phone.svg", 400, 790, '<clipPath id="p"><rect width="400" height="790" rx="28"/></clipPath><g clip-path="url(#p)">'
        + rect(0, 0, 400, 790, 0, GREEN) + paper
        + mark(26, 28, 38) + BOLD.draw("Handset Store", 76, 54, 20, BLACK)
        + lines(BOLD, "Stop paying\nfor apps.", 24, 136, 62, BLACK, lead=1.0, track=-0.045)
        + lines(TEXT, "Handset finds free apps that can\nreplace the ones you pay for, and\nkeeps them up to date.", 26, 240, 18, BLACK) + "</g>", css, title)


# ---- bar at the top and the buttons ----

def bar():
    """Five pills in a row, each its own link. Joined slices would show thin lines at some window widths."""
    items = [("logo", "Handset"), ("apps", "Free apps"), ("ask", "Requests"), ("news", "What's new"), ("get", "Download")]
    for phone in (False, True):
        w, h, size, gap, radius = (80, 48, 12.5, 2, 16) if phone else (180, 60, 16, 4, 20)
        for name, label in items:
            fill, ink = (LIME, "#121600") if name == "get" else ("#17171A", WHITE)
            face, y = BOLD if name in ("logo", "get") else TEXT, h / 2 + size * .36
            if name == "logo":
                body = mark(24, 8, 32) if phone else mark(30, 12, 36) + face.draw(label, 76, y, size, ink)
            else:
                body = face.draw(label, w / 2, y, size, ink, "middle")
            svg(f"bar-{name}{'-phone' if phone else ''}.svg", w, h, rect(gap, 0, w - 2 * gap, h, radius, fill) + body, title=label)


def buttons():
    svg("get.svg", 400, 72, rect(0, 0, 400, 72, 36, LIME) + BOLD.draw("Download for Android", 200, 44, 22, "#121600", "middle"), title="Download for Android")
    for tone, fill, ink in (("light", "#E9EAEE", BLACK), ("dark", "#2C2C2E", WHITE)):
        for name, label in (("browse", "See the free apps"), ("submit", "Ask for an app")):
            svg(f"{name}-{tone}.svg", 200, 72, rect(0, 0, 200, 72, 36, fill) + BOLD.draw(label, 100, 42, 17, ink, "middle"), title=label)


# ---- real screenshots, whole, with round corners ----

def rounded(picture, name, width, radius):
    picture = picture.convert("RGB").resize((width, round(width * picture.height / picture.width)), Image.LANCZOS)
    mask = Image.new("L", (picture.width * 4, picture.height * 4))
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, mask.width - 1, mask.height - 1), radius * 4, fill=255)
    picture.putalpha(mask.resize(picture.size, Image.LANCZOS))
    picture.save(OUT / f"{name}.webp", quality=88, method=6)


def screenshots():
    for name, shot in (("home", "01_home_savings"), ("app", "02_app_page"), ("phone", "05_my_phone"), ("tv", "03_tv_and_pc")):
        rounded(Image.open(SHOTS / f"{shot}.png"), name, 540, 40)


if __name__ == "__main__":
    for draw_part in (hero, bar, buttons, screenshots):
        draw_part()
