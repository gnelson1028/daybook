"""Writes Daybook's launcher icon vectors (108x108 adaptive-icon foregrounds) into res/."""
import math, os, sys
RES = sys.argv[1]
CREAM, CREAM2, CLAY, ESPRESSO = "#FFF6EBDD", "#FFE2CDB5", "#FFD2734A", "#FF2A1C15"

def tick_outline(pts, w):
    """Closed outline of a thick polyline (miter join, round caps) as pathData."""
    h = w / 2
    def norm(a, b):
        dx, dy = b[0]-a[0], b[1]-a[1]; l = math.hypot(dx, dy); return (-dy/l, dx/l)
    n1, n2 = norm(pts[0], pts[1]), norm(pts[1], pts[2])
    def miter(p, na, nb, s):
        mx, my = na[0]+nb[0], na[1]+nb[1]; ml = math.hypot(mx, my); mx, my = mx/ml, my/ml
        k = h / (mx*na[0] + my*na[1]); return (p[0]+s*mx*k, p[1]+s*my*k)
    L = [(pts[0][0]+n1[0]*h, pts[0][1]+n1[1]*h), miter(pts[1], n1, n2, 1), (pts[2][0]+n2[0]*h, pts[2][1]+n2[1]*h)]
    R = [(pts[2][0]-n2[0]*h, pts[2][1]-n2[1]*h), miter(pts[1], n1, n2, -1), (pts[0][0]-n1[0]*h, pts[0][1]-n1[1]*h)]
    f = lambda p: f"{p[0]:.2f},{p[1]:.2f}"
    return (f"M{f(L[0])}L{f(L[1])}L{f(L[2])}A{h},{h} 0 0 0 {f(R[0])}"
            f"L{f(R[1])}L{f(R[2])}A{h},{h} 0 0 0 {f(L[0])}Z")

def fill(d, c, even=False):
    ft = ' android:fillType="evenOdd"' if even else ""
    return f'    <path android:fillColor="{c}"{ft} android:pathData="{d}"/>\n'
def stroke(d, c, w):
    return (f'    <path android:strokeColor="{c}" android:strokeWidth="{w}" android:strokeLineCap="round" '
            f'android:strokeLineJoin="round" android:pathData="{d}"/>\n')
def vector(body, size=108, vp=108, tx=0, ty=0, scale=1.0):
    if tx or ty:
        body = f'  <group android:translateX="{tx}" android:translateY="{ty}">\n{body}  </group>\n'
    if scale != 1.0:
        body = (f'  <group android:pivotX="54" android:pivotY="54" android:scaleX="{scale}" android:scaleY="{scale}">\n'
                f'{body}  </group>\n')
    g = body
    return (f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size}dp" android:height="{size}dp"\n'
            f'    android:viewportWidth="{vp}" android:viewportHeight="{vp}">\n{g}</vector>\n')

BELL = "M54,27c-12.5,0 -20,9.5 -20,21v11l-5,8.5h50l-5,-8.5v-11c0,-11.5 -7.5,-21 -20,-21z"
BELL_TICK = tick_outline([(45.5, 50), (52, 57), (64, 43.5)], 5.5)
D_BOX = "M38,31h14a23,23 0 0 1 0,46h-14a5,5 0 0 1 -5,-5v-36a5,5 0 0 1 5,-5z"
D_SOLID = "M34,28h18a26,26 0 0 1 0,52h-18z"
SUN = "M40,68a11,11 0 0 1 22,0z"
HORIZON = "M41.75,71h22.5a1.75,1.75 0 0 1 0,3.5h-22.5a1.75,1.75 0 0 1 0,-3.5z"

icons = {
    # 3 · Reminder, handled (default): bell with the tick cut out, clay clapper.
    "bell": (ESPRESSO, fill(BELL + BELL_TICK, CREAM, True) + fill("M49,74a5,5 0 1 0 10,0a5,5 0 1 0 -10,0z", CLAY), None),
    # 1 · Checkbox monogram.
    "checkbox": (ESPRESSO, stroke(D_BOX, CREAM, 5.5) + stroke("M41,53l8.5,9l22,-30", CLAY, 7), None),
    # 2 · Time to tick.
    "clock": (ESPRESSO,
              fill("M27,54a27,27 0 1 0 54,0a27,27 0 1 0 -54,0zM32,54a22,22 0 1 1 44,0a22,22 0 1 1 -44,0z", CREAM, True)
              + stroke("M54,31.5v4M76.5,54h-4M54,76.5v-4M31.5,54h4", CREAM, 3)
              + stroke("M45,46l9,10l12,-19", CLAY, 6)
              + fill("M50.8,56a3.2,3.2 0 1 0 6.4,0a3.2,3.2 0 1 0 -6.4,0z", CREAM), None),
    # 7 · Checkbox clock: the D checkbox as a watch face, its hands making the tick.
    "dial": (ESPRESSO,
             stroke(D_BOX, CREAM, 4.5)
             + stroke("M53,37.5v3.5M69.5,54h-3.5M53,70.5v-3.5M38.5,54h3.5", CREAM2, 2.5)
             + stroke("M45,49l8,8l9.5,-14", CLAY, 5.5)
             + fill("M50.2,57a2.8,2.8 0 1 0 5.6,0a2.8,2.8 0 1 0 -5.6,0z", CREAM), None),
    # A · Ribbon journal.
    "journal": (ESPRESSO,
                fill("M39,24h30a7,7 0 0 1 7,7v44a7,7 0 0 1 -7,7h-30a7,7 0 0 1 -7,-7v-44a7,7 0 0 1 7,-7z", CREAM)
                + fill("M35.5,24h0a3.5,3.5 0 0 1 3.5,3.5v51a3.5,3.5 0 0 1 -3.5,3.5h0a3.5,3.5 0 0 1 -3.5,-3.5v-51a3.5,3.5 0 0 1 3.5,-3.5z", CREAM2)
                + fill("M60,24h9v64l-4.5,-5l-4.5,5z", CLAY), None),
    # B · Sunrise monogram (clay background; the sun and horizon are cut out of the D).
    "sunrise": ("#FFB85C38", fill(D_SOLID + SUN + HORIZON, "#FFFBF3E8", True), None),
    # C · Open book, new day.
    "book": ("#FF25302A",
             fill("M42,44a12,12 0 1 0 24,0a12,12 0 1 0 -24,0z", "#FFE3B262")
             + fill("M54,76C46,70 36,69 27,71V45C36,43 46,44 54,50Z", CREAM)
             + fill("M54,76C62,70 72,69 81,71V45C72,43 62,44 54,50Z", CREAM2), None),
}

colors = []
for key, (bg, body, _) in icons.items():
    open(f"{RES}/drawable/ic_logo_{key}.xml", "w").write(vector(body, scale=0.86))  # breathing room inside the mask
    open(f"{RES}/mipmap-anydpi-v26/ic_launcher_{key}.xml", "w").write(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        f'    <background android:drawable="@color/logo_{key}_bg" />\n'
        f'    <foreground android:drawable="@drawable/ic_logo_{key}" />\n'
        f'    <monochrome android:drawable="@drawable/ic_logo_{key}" />\n'
        '</adaptive-icon>\n')
    colors.append(f'    <color name="logo_{key}_bg">{bg}</color>')
open(f"{RES}/values/logo_colors.xml", "w").write(
    '<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated: launcher icon backgrounds. -->\n<resources>\n'
    + "\n".join(colors) + "\n</resources>\n")
# Notification / reminder-card mark: the bell with its tick cut out, cropped to fill a 24dp icon.
open(f"{RES}/drawable/ic_notification.xml", "w").write(
    vector(fill(BELL + BELL_TICK, "#FFFFFFFF", True) + fill("M49,74a5,5 0 1 0 10,0a5,5 0 1 0 -10,0z", "#FFFFFFFF"),
           size=24, vp=60, tx=-24, ty=-22))
print("ok")
