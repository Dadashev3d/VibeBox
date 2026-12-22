"""Draws every state of the installer window: python screens.py <version> <size MB> <output folder> [scale ...]
One page holds all states side by side, Edge photographs it once per language and display scale, then it is cut."""
import math, os, pathlib, subprocess, sys, tempfile
from PIL import Image
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

HERE = pathlib.Path(__file__).resolve().parent
SRC = HERE.parent.parent
FONT_FILE = SRC / "desktopApp/src/jvmMain/composeResources/font/onest.ttf"
FONT = FONT_FILE.as_uri()
LOGO = (SRC / "shared/src/commonMain/composeResources/drawable/vibebox_logo.png").as_uri()
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
W, H = 760, 440
# The same rectangles are in VibeBox.iss.
CLOSE, CHANGE, TOGGLE = (700, 16, 44, 44), (596, 164, 112, 48), (264, 224, 448, 48)
WAVE, MAIN, SECOND = (52, 328, 440, 64), (520, 328, 192, 64), (312, 328, 192, 64)

TEXT = {
    "ru": dict(
        start=("VibeBox", "Версия %s, на диске займёт %s МБ", "Установить", None),
        busy=("VibeBox", "Копируем файлы. Обычно это меньше минуты.", "Отмена", None),
        done=("Готово,\nможно слушать", "Первый запуск занимает до полуминуты, окно появится не сразу.", "Запустить", None),
        newer=("Здесь уже новее", "В этой папке стоит VibeBox новее, чем %s. Оставьте её или выберите другую папку.", "Другая папка", "Закрыть"),
        foreign=("Папка занята", "В ней лежат чужие папки «app» или «runtime». Выберите для VibeBox другую.", "Другая папка", "Закрыть"),
        open=("VibeBox сейчас открыт", "Он закроется, и установка продолжится.", "Продолжить", "Отмена"),
        change="Изменить", icon="Значок на рабочем столе"),
    "en": dict(
        start=("VibeBox", "Version %s, takes %s MB on disk", "Install", None),
        busy=("VibeBox", "Copying files. This usually takes less than a minute.", "Cancel", None),
        done=("Ready to play", "The first start takes up to half a minute before the window appears.", "Start", None),
        newer=("Newer one is here", "This folder has a VibeBox newer than %s. Keep it or choose another folder.", "Other folder", "Close"),
        foreign=("Folder is taken", "It has “app” or “runtime” folders of something else. Choose another one for VibeBox.", "Other folder", "Close"),
        open=("VibeBox is open", "It will close, then the installation continues.", "Continue", "Cancel"),
        change="Change", icon="Desktop icon"),
}
STATES = ["start", "busy", "done", "newer", "foreign", "open"]

CSS = """
@font-face{font-family:Onest;src:url('%s');font-weight:100 900}
*{box-sizing:border-box;margin:0}body{background:#000;font-family:Onest;color:#F2F6F5;width:%dpx}
.w{position:absolute;width:760px;height:440px;background:#0E1C22;overflow:hidden}.w>*{position:absolute}
.art{left:48px;top:64px;width:176px;height:176px;border-radius:40px;overflow:hidden;box-shadow:0 16px 36px rgba(0,0,0,.38)}.art img{width:100%%;height:100%%;display:block}
h1{font-weight:800;line-height:1.08;letter-spacing:-.02em;white-space:pre-line;text-wrap:balance}p{color:#BACACE;font-size:16px;line-height:1.5;text-wrap:pretty}
.path{left:264px;top:160px;width:448px;height:56px;background:#182B33;border-radius:18px}
.b{display:flex;align-items:center;justify-content:center;font-weight:700}
.main{background:#FFC24B;color:#1B1402;border-radius:22px;font-size:18px}.h .main{background:#FFD27A}
.tonal{background:#223941;color:#F2F6F5;border-radius:22px;font-size:18px;font-weight:600}.h .tonal{background:#2F4A54}
.change{color:#FFC24B;border-radius:14px;font-size:15px;font-weight:600}.h .change{background:#223941}
.close{border-radius:14px}.h .close{background:#223941}.close svg{stroke:#BACACE}.h .close svg{stroke:#F2F6F5}
.tog{display:flex;align-items:center;justify-content:space-between;font-size:16px;font-weight:500;padding:0 16px 0 20px;border-radius:16px}.h .tog{background:#14262D}
.sw{width:52px;height:32px;border-radius:16px;background:#223941;position:relative}.sw i{position:absolute;left:6px;top:6px;width:20px;height:20px;border-radius:10px;background:#A9BCC2}
.on .sw{background:#FFC24B}.on .sw i{left:24px;top:4px;width:24px;height:24px;border-radius:12px;background:#1B1402}
.bar{left:24px;top:304px;width:712px;height:112px;border-radius:32px;background:#182B33}
.wave i{position:absolute;width:4px;border-radius:2px;background:#36525C}.lit .wave i{background:#FFC24B}
"""


def box(r):
    return "left:%dpx;top:%dpx;width:%dpx;height:%dpx" % r


def wave():
    bars = []
    for i in range(55):
        a = i / 54
        env = 0.35 + 0.65 * math.sin(math.pi * min(1, a * 1.08)) ** 0.7
        beat = 0.55 + 0.45 * abs(math.sin(i * 1.7) * math.cos(i * 0.61 + 0.8))
        h = max(8, min(60, round(64 * env * beat / 4) * 4))
        bars.append('<i style="left:%dpx;top:%dpx;height:%dpx"></i>' % (i * 8, (64 - h) // 2, h))
    return '<div class="wave" style="%s">%s</div>' % (box(WAVE), "".join(bars))


def window(lang, state, cls, x, y, version, size):
    t = TEXT[lang]
    title, body, main, second = t[state]
    if "%s" in body:
        body = body % ((version, size) if state == "start" else version)
    big = state in ("start", "busy")
    lines = title.count("\n") + 1
    top = 64 if state == "start" else 92 if big else (72 if lines == 2 else 92)
    font = 52 if big else 40
    o = ['<div class="w %s" style="left:%dpx;top:%dpx">' % (cls, x, y)]
    o.append('<div class="art"><img src="%s"></div>' % LOGO)
    o.append('<div style="left:264px;top:%dpx;width:424px"><h1 style="font-size:%dpx">%s</h1><p style="margin-top:%dpx">%s</p></div>' % (top, font, title, 4 if state == "start" else 12, body))
    o.append('<div class="b close" style="%s"><svg width="16" height="16" fill="none" stroke-width="2" stroke-linecap="round"><path d="M2 2 14 14M14 2 2 14"/></svg></div>' % box(CLOSE))
    if state == "start":
        o.append('<div class="path"></div><div class="b change" style="%s">%s</div>' % (box(CHANGE), t["change"]))
        o.append('<div class="tog" style="%s">%s<div class="sw"><i></i></div></div>' % (box(TOGGLE), t["icon"]))
    o.append('<div class="bar"></div>')
    if second:
        o.append('<div class="b tonal" style="%s">%s</div>' % (box(SECOND), second))
    else:
        o.append(wave())
    o.append('<div class="b %s" style="%s">%s</div></div>' % ("tonal" if state == "busy" else "main", box(MAIN), main))
    return "".join(o)


def main():
    version, size, out = sys.argv[1], sys.argv[2], pathlib.Path(sys.argv[3])
    scales = [int(s) for s in sys.argv[4:]] or [100, 125, 150, 175, 200, 250]
    out.mkdir(parents=True, exist_ok=True)
    variants = ["", "h", "on lit", "h on"]
    with tempfile.TemporaryDirectory() as tmp:
        jobs = []
        for lang in TEXT:
            tiles = "".join(window(lang, s, v, c * W, r * H, version, size) for r, s in enumerate(STATES) for c, v in enumerate(variants))
            page = pathlib.Path(tmp, lang + ".html")
            page.write_text("<meta charset=utf-8><style>%s</style>%s" % (CSS % (FONT, W * 4), tiles), "utf-8")
            for sc in scales:
                shot = os.path.join(tmp, "%s%d.png" % (lang, sc))
                subprocess.run([EDGE, "--headless", "--disable-gpu", "--no-first-run", "--hide-scrollbars", "--allow-file-access-from-files", "--user-data-dir=" + os.path.join(tmp, "p"),
                                "--force-device-scale-factor=%g" % (sc / 100), "--window-size=%d,%d" % (W * 4, H * len(STATES)), "--virtual-time-budget=3000", "--screenshot=" + shot, page.as_uri()],
                               check=True, capture_output=True, timeout=60)
                jobs.append((lang, sc, shot))
        for lang, sc, shot in jobs:
            im = Image.open(shot).convert("RGB")
            assert im.size == (W * 4 * sc // 100, H * len(STATES) * sc // 100), (im.size, sc)

            def cut(name, state, variant, r):
                x, y = variant * W + r[0], STATES.index(state) * H + r[1]
                im.crop([v * sc // 100 for v in (x, y, x + r[2], y + r[3])]).save(out / ("%s_%d_%s.png" % (lang, sc, name)), optimize=True)

            for s in STATES:
                cut(s, s, 0, (0, 0, W, H))
                cut(s + "_main", s, 1, MAIN)
                if TEXT[lang][s][3]:
                    cut(s + "_second", s, 1, SECOND)
            cut("close", "start", 1, CLOSE)
            cut("change", "start", 1, CHANGE)
            for name, v in (("off_hot", 1), ("on", 2), ("on_hot", 3)):
                cut(name, "start", v, TOGGLE)
            cut("wave", "start", 2, WAVE)
    # The folder line is live text, and Windows cannot use the variable font there.
    font = instancer.instantiateVariableFont(TTFont(FONT_FILE), {"wght": 500})
    for i, value in ((1, "Onest Medium"), (2, "Regular"), (4, "Onest Medium"), (6, "Onest-Medium")):
        font["name"].setName(value, i, 3, 1, 0x409)
    for i in (16, 17):
        font["name"].removeNames(nameID=i)
    font.save(out / "onest-medium.ttf")


main()
