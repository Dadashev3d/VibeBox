"""Writes the moving start picture of VibeBox for Android: python splash.py <res folder>
The bars move as in the Windows picture. The system shows only the middle circle, 192 of the 288 dp.
The animation must be endless: Android 13 and newer hold the picture back for one with an end, even when the program is ready."""
import pathlib, sys

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "windows"))
from splash import LOOP, level

BARS, WIDTH, STEP, BASE, LENGTH = 10, 6.4, 11.4, 211, 34
KEYS = 24
TILE, TOP = 92, 70


def height(i, t):
    return max(0.02, level(i * 13 / (BARS - 1), t % 1))


def shine(k):
    return min(1, 0.55 + 0.7 * k)


paths, targets = [], []
for i in range(BARS):
    x = 144 + (i - (BARS - 1) / 2) * STEP
    paths.append(f"""            <path android:name="bar{i}" android:pathData="M{x:.1f},{BASE}V{BASE - LENGTH}" android:strokeColor="#C8F135" android:strokeWidth="{WIDTH}" android:strokeLineCap="round" android:trimPathEnd="{height(i, 0):.3f}" android:strokeAlpha="{shine(height(i, 0)):.3f}" />""")
    holders = []
    for name, value in (("trimPathEnd", lambda k: k), ("strokeAlpha", shine)):
        keys = "\n".join(f"""                    <keyframe android:fraction="{n / KEYS:.4f}" android:value="{value(height(i, n / KEYS)):.3f}" android:valueType="floatType" android:interpolator="@android:anim/linear_interpolator" />""" for n in range(KEYS + 1))
        holders.append(f"""                <propertyValuesHolder android:propertyName="{name}" android:valueType="floatType">\n{keys}\n                </propertyValuesHolder>""")
    targets.append(f"""    <target android:name="bar{i}">
        <aapt:attr name="android:animation">
            <objectAnimator android:duration="{LOOP}" android:repeatCount="infinite" android:interpolator="@android:anim/linear_interpolator">
""" + "\n".join(holders) + """
            </objectAnimator>
        </aapt:attr>
    </target>""")

left, right, bottom, r = 144 - TILE / 2, 144 + TILE / 2, TOP + TILE, TILE * 0.24
tile = f"M{left + r:.1f},{TOP}H{right - r:.1f}A{r:.1f},{r:.1f} 0 0 1 {right},{TOP + r:.1f}V{bottom - r:.1f}A{r:.1f},{r:.1f} 0 0 1 {right - r:.1f},{bottom}H{left + r:.1f}A{r:.1f},{r:.1f} 0 0 1 {left},{bottom - r:.1f}V{TOP + r:.1f}A{r:.1f},{r:.1f} 0 0 1 {left + r:.1f},{TOP}Z"
icon = (HERE.parent.parent / "androidApp/src/main/res/drawable/app_icon_muzyka_foreground.xml").read_text(encoding="utf-8")
icon = [line.strip() for line in icon.splitlines() if "<path" in line]
scale = 0.94 * TILE / 79
text = f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Written by packaging/android/splash.py -->
<animated-vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt">
    <aapt:attr name="android:drawable">
        <vector android:width="288dp" android:height="288dp" android:viewportWidth="288" android:viewportHeight="288">
            <path android:pathData="{tile}" android:fillColor="#C8F135" />
            <group android:pivotX="54" android:pivotY="54" android:scaleX="{scale:.4f}" android:scaleY="{scale:.4f}" android:translateX="90" android:translateY="{TOP + TILE / 2 - 54 + 1:.1f}">
""" + "\n".join("                " + line for line in icon) + "\n            </group>\n" + "\n".join(paths) + """
        </vector>
    </aapt:attr>
""" + "\n".join(targets) + "\n</animated-vector>\n"
(pathlib.Path(sys.argv[1]) / "drawable/splash_equalizer.xml").write_text(text, encoding="utf-8", newline="\n")
