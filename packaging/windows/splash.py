"""Draws the start picture of VibeBox for Windows: python splash.py <output folder>
The output belongs in desktopApp/src/desktopMain/resources/splash. Java shows it before the program itself is loaded, plays it by itself
and picks the file for the display scale by its name. A GIF has no half transparent pixels, so the card has a thin outline instead of a shadow.

Java never plays a GIF faster than 10 frames a second. splash-bars*.png holds the same movement in small steps, one below the other,
and utils/StartupSplash.kt plays it over the GIF as soon as the program runs. AREA, STEPS and LOOP are repeated there."""
import math, pathlib, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = pathlib.Path(__file__).resolve().parent
RES = HERE.parent.parent / "desktopApp/src/jvmMain/composeResources"
W, H, S = 480, 280, 4
SCALES = {100: "", 125: "@125pct", 150: "@150pct", 175: "@175pct", 200: "@2x", 250: "@250pct", 300: "@3x"}
BACK, LIME = (0x0E, 0x1C, 0x22), (0xC8, 0xF1, 0x35)
LOOP = 1200  # ms, two beats
FRAMES, STEPS = 12, 72
AREA = (200, 140, 400, 208)  # around the bars; multiples of 4 stay whole pixels at every scale
GLOW, SHADES = 0.075, 28

BARS, BAR, STEP, LOW, HIGH = 14, 8, 14, 8, 62
LEFT, BASE = 206, 206


def level(i, t):
    """How high bar i stands at t (0..1 of the loop), 0..1. A beat pushes the low bars on the left, the high ones answer between beats."""
    x = i / (BARS - 1)
    beat, off = (math.exp(-3.4 * p) * (1 - math.exp(-30 * p)) for p in ((t * 2) % 1, (t * 2 + 0.5) % 1))
    shape = 0.5 + 0.5 * math.sin(i * 2.4 + 0.6)
    wave = 0.5 + 0.5 * math.sin(2 * math.pi * (t * (2 + (i * 5) % 3) + i * 0.41))
    value = 0.04 + 0.42 * wave * (0.45 + 0.55 * shape) + beat * (1 - x) ** 0.7 * (0.55 + 0.6 * shape) + 0.95 * off * x ** 0.7 * (0.5 + 0.6 * shape)
    return max(0.0, min(1.0, value))


def mix(a, b, k):
    return tuple(round(p + (q - p) * k) for p, q in zip(a, b))


def rounded(size, box, radius):
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).rounded_rectangle(box, radius, fill=255)
    return mask


SIZE = (W * S, H * S)
CARD = rounded(SIZE, [0, 0, W * S - 1, H * S - 1], 26 * S)


def glow(size):
    """How much lime shines through the dark card, 0..255 of the strongest place."""
    light = Image.new("L", SIZE, 0)
    ImageDraw.Draw(light).ellipse([-90 * S, -60 * S, 290 * S, 320 * S], fill=255)
    return np.asarray(light.filter(ImageFilter.GaussianBlur(60 * S)).resize(size, Image.LANCZOS), dtype=float)


def tint(light):
    return np.array(BACK) + (np.array(LIME) - BACK) * (np.asarray(light)[..., None] / 255 * GLOW)


def face():
    """The card without the equalizer, S times larger than on a plain display."""
    face = Image.fromarray(tint(glow(SIZE)).round().astype(np.uint8), "RGB")
    logo = Image.open(RES / "drawable/vibebox_logo.png").convert("RGBA").resize((128 * S, 128 * S), Image.LANCZOS)
    face.paste(logo, (44 * S, 76 * S), logo)
    font = ImageFont.truetype(str(RES / "font/onest.ttf"), 50 * S)
    font.set_variation_by_axes([800])
    ImageDraw.Draw(face).text((203 * S, 104 * S), "VibeBox", font=font, fill="#F2F6F5", anchor="lm")
    return face


def outline(size):
    """A thin light line along the inner side of the edge, a pixel or two wide."""
    line = Image.new("L", SIZE, 0)
    ImageDraw.Draw(line).rounded_rectangle([0, 0, SIZE[0] - 1, SIZE[1] - 1], 26 * S, outline=255, width=round(1.4 * S))
    return line.resize(size, Image.LANCZOS)


def bars(draw, t):
    for i in range(BARS):
        k = level(i, t)
        h = LOW + (HIGH - LOW) * k
        x = LEFT + i * STEP
        box = [x * S, (BASE - h) * S, (x + BAR) * S - 1, BASE * S - 1]
        draw.rounded_rectangle(box, BAR / 2 * S, fill=mix((0x55, 0x8A, 0x3A), LIME, min(1, k * 1.5)))


def frames(percent, count):
    """RGB frames of the whole picture at this display scale."""
    size = tuple(round(v * percent / 100 / S) for v in SIZE)
    for n in range(count):
        big = FACE.copy()
        bars(ImageDraw.Draw(big), n / count)
        small = big.resize(size, Image.LANCZOS)
        small.paste(Image.new("RGB", size, "#35505A"), (0, 0), outline(size))
        yield small


def save(percent, name, bars_name):
    pictures = [np.asarray(picture).astype(int) for picture in frames(percent, STEPS)]
    height, width, _ = pictures[0].shape
    clear = np.asarray(CARD.resize((width, height), Image.LANCZOS)) < 128
    # The glow gets its own colors and a fine grain, or it falls apart into stripes. All other pixels share the rest of the palette.
    light = glow((width, height))
    plain = tint(light)
    shades = tint(np.linspace(0, 255, SHADES)).round().astype(int)
    shade = np.floor(light / 255 * (SHADES - 1) + np.random.default_rng(1).random(light.shape)).clip(0, SHADES - 1).astype(int)
    drawn = [np.abs(picture - plain).max(axis=2) > 2 for picture in pictures]
    colors = np.unique(np.concatenate([p[d & ~clear] for p, d in zip(pictures, drawn)]), axis=0)
    strip = Image.fromarray(colors[None].astype(np.uint8), "RGB")
    rest = 255 - SHADES
    palette = np.array(strip.quantize(rest, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE).getpalette()).reshape(-1, 3)[:rest]
    key = lambda c: c[..., 0] << 16 | c[..., 1] << 8 | c[..., 2]
    nearest = np.concatenate([((c[:, None] - palette[None]) ** 2).sum(axis=2).argmin(axis=1) for c in np.array_split(colors, len(colors) // 2000 + 1)])
    every = np.concatenate([shades, palette, np.zeros((256 - SHADES - len(palette), 3), int)]).astype(np.uint8).tobytes()

    def indexed(index):
        image = Image.fromarray(index.astype(np.uint8), "P")
        image.putpalette(every)
        return image

    out = []
    for picture, own in zip(pictures, drawn):
        index = shade.copy()
        index[own & ~clear] = SHADES + nearest[np.searchsorted(key(colors), key(picture[own & ~clear]))]
        index[clear] = 255
        out.append(index)
    x0, y0, x1, y1 = (v * percent // 100 for v in AREA)
    indexed(np.concatenate([index[y0:y1, x0:x1] for index in out])).save(bars_name, optimize=True)
    gif = [indexed(index) for index in out[:: STEPS // FRAMES]]
    gif[0].save(name, save_all=True, append_images=gif[1:], duration=LOOP // FRAMES, loop=0, transparency=255, disposal=1, optimize=False)


if __name__ == "__main__":
    FACE = face()
    out = pathlib.Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    for percent, name in SCALES.items():
        save(percent, out / f"splash{name}.gif", out / f"splash-bars@{percent}pct.png")
        if percent > 100 and name != f"@{percent}pct":
            (out / f"splash@{percent}pct.gif").write_bytes((out / f"splash{name}.gif").read_bytes())
