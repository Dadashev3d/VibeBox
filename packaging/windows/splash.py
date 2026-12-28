"""Draws the start picture of VibeBox for Windows: python splash.py <output folder>
The output belongs in desktopApp/src/desktopMain/resources/splash. Java shows it before the program itself is loaded and picks the file for the display scale by its name."""
import pathlib, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = pathlib.Path(__file__).resolve().parent
RES = HERE.parent.parent / "desktopApp/src/jvmMain/composeResources"
W, H, PAD, S = 480, 280, 24, 4
SCALES = {100: "", 125: "@125pct", 150: "@150pct", 175: "@175pct", 200: "@2x", 250: "@250pct", 300: "@3x"}


def rounded(size, box, radius):
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).rounded_rectangle(box, radius, fill=255)
    return mask


def draw():
    """The card with a soft shadow around it, S times larger than on a plain display."""
    size = ((W + 2 * PAD) * S, (H + 2 * PAD) * S)
    card = rounded(size, [PAD * S, PAD * S, (PAD + W) * S - 1, (PAD + H) * S - 1], 28 * S)
    shadow = Image.new("L", size, 0)
    shadow.paste(card, (0, 5 * S))
    shadow = shadow.filter(ImageFilter.GaussianBlur(7 * S)).point(lambda v: int(v * 0.42))
    image = Image.merge("RGBA", [Image.new("L", size, 0)] * 3 + [shadow])

    face = Image.new("RGB", size, "#0E1C22")
    glow = Image.new("L", size, 0)
    ImageDraw.Draw(glow).ellipse([(PAD - 90) * S, (PAD - 60) * S, (PAD + 290) * S, (PAD + 320) * S], fill=16)
    face.paste(Image.new("RGB", size, "#C8F135"), (0, 0), glow.filter(ImageFilter.GaussianBlur(60 * S)))
    logo = Image.open(RES / "drawable/vibebox_logo.png").convert("RGBA").resize((128 * S, 128 * S), Image.LANCZOS)
    face.paste(logo, ((PAD + 44) * S, (PAD + 76) * S), logo)
    pen = ImageDraw.Draw(face)
    font = ImageFont.truetype(str(RES / "font/onest.ttf"), 50 * S)
    font.set_variation_by_axes([800])
    pen.text(((PAD + 204) * S, (PAD + 122) * S), "VibeBox", font=font, fill="#F2F6F5", anchor="lm")
    # A still sound wave in the place where other programs draw a progress bar.
    heights = [8, 14, 22, 12, 18, 28, 20, 10, 16, 24, 30, 18, 12, 20, 26, 14, 8, 16, 22, 12]
    for i, h in enumerate(heights):
        x, y = PAD + 207 + i * 10, PAD + 182
        color = "#C8F135" if i < 7 else "#36525C"
        pen.rounded_rectangle([x * S, (y - h / 2) * S, (x + 4) * S, (y + h / 2) * S], 2 * S, fill=color)
    image.paste(face, (0, 0), card)
    return image


if __name__ == "__main__":
    out = pathlib.Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    picture = draw()
    for percent, name in SCALES.items():
        size = tuple(round(v * percent / 100 / S) for v in picture.size)
        names = {name, f"@{percent}pct"} if percent > 100 else {name}
        for each in names:
            picture.resize(size, Image.LANCZOS).save(out / f"splash{each}.png", optimize=True)
