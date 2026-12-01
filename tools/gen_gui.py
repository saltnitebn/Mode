#!/usr/bin/env python3
"""Génère les sprites d'interface du mod (style médiéval : parchemin, bois sombre, dorures).

Usage : python3 tools/gen_gui.py
Sortie : src/main/resources/assets/colonie/textures/gui/sprites/*.png (+ .mcmeta « nine_slice »).
Les textures de bord et de centre sont raccordables (bruit périodique), car Minecraft les répète.
"""
import json
import math
import random
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/colonie/textures/gui/sprites"
OUT.mkdir(parents=True, exist_ok=True)

OUTLINE = (30, 19, 10)
PARCH = (232, 213, 170)
PARCH_DARK = (219, 196, 150)
WOOD = (92, 60, 33)
GOLD = (204, 160, 70)
GOLD_HI = (240, 206, 116)
GOLD_LO = (150, 110, 44)


def clamp(v):
    return max(0, min(255, int(round(v))))


def mul(c, f):
    return tuple(clamp(v * f) for v in c[:3])


def periodic_noise(w, h, cx, cy, seed):
    """Bruit de valeur lissé, périodique en x (période w) et en y (période h)."""
    r = random.Random(seed)
    grid = [[r.random() for _ in range(cx)] for _ in range(cy)]

    def smooth(t):
        return t * t * (3 - 2 * t)

    out = [[0.0] * w for _ in range(h)]
    for y in range(h):
        fy = y / h * cy
        y0 = int(fy)
        ty = smooth(fy - y0)
        y1 = (y0 + 1) % cy
        y0 %= cy
        for x in range(w):
            fx = x / w * cx
            x0 = int(fx)
            tx = smooth(fx - x0)
            x1 = (x0 + 1) % cx
            x0 %= cx
            a = grid[y0][x0] * (1 - tx) + grid[y0][x1] * tx
            b = grid[y1][x0] * (1 - tx) + grid[y1][x1] * tx
            out[y][x] = a * (1 - ty) + b * ty
    return out


def parchment_tile(w, h, base, seed):
    n1 = periodic_noise(w, h, 3, 3, seed)
    n2 = periodic_noise(w, h, 6, 6, seed + 1)
    n3 = periodic_noise(w, h, 12, 12, seed + 2)
    r = random.Random(seed + 3)
    tile = [[None] * w for _ in range(h)]
    for y in range(h):
        for x in range(w):
            v = 0.55 * n1[y][x] + 0.3 * n2[y][x] + 0.15 * n3[y][x]
            f = 0.94 + 0.10 * v + r.uniform(-0.018, 0.018)
            if r.random() < 0.012:
                f -= 0.05
            tile[y][x] = mul(base, f)
    return tile


def wood_tile(w, h, base, seed, horizontal=True):
    """Grain du bois le long de l'axe horizontal (ou vertical), périodique sur les deux axes."""
    L, T = (w, h) if horizontal else (h, w)
    r = random.Random(seed)
    rows = periodic_noise(1, T, 1, max(2, T // 2), seed)
    streak = periodic_noise(L, T, max(2, L // 12), max(2, T // 2), seed + 5)
    tile = [[None] * w for _ in range(h)]
    for a in range(T):
        for b in range(L):
            f = 0.86 + 0.24 * rows[a][0] + 0.16 * (streak[a][b] - 0.5) + r.uniform(-0.035, 0.035)
            x, y = (b, a) if horizontal else (a, b)
            tile[y][x] = mul(base, f)
    return tile


def save(name, img, nine=None):
    img.save(OUT / f"{name}.png")
    meta = OUT / f"{name}.png.mcmeta"
    if nine is not None:
        border = nine if isinstance(nine, int) else {"left": nine[0], "top": nine[1], "right": nine[2], "bottom": nine[3]}
        meta.write_text(json.dumps({"gui": {"scaling": {"type": "nine_slice", "width": img.width,
                                                         "height": img.height, "border": border}}}, indent=2) + "\n")
    elif meta.exists():
        meta.unlink()


# ------------------------------------------------------------------ cadre principal
def frame():
    W = H = 64
    B = 8
    C = W - 2 * B
    parch = parchment_tile(C, C, PARCH, 11)
    wood_h = wood_tile(C, 4, WOOD, 21, True)
    wood_v = wood_tile(4, C, WOOD, 22, False)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            top_left = min(x, y) == d
            if d == 0:
                c = OUTLINE
            elif d <= 4:
                if min(y, H - 1 - y) <= min(x, W - 1 - x):  # bord haut/bas
                    c = wood_h[d - 1][(x - B) % C]
                else:
                    c = wood_v[(y - B) % C][d - 1]
                if d == 1:
                    c = mul(c, 1.28 if top_left else 0.9)
                elif d == 4:
                    c = mul(c, 0.82 if top_left else 0.72)
            elif d == 5:
                c = GOLD_HI if top_left else GOLD_LO
                if min(x, W - 1 - x) > B and min(y, H - 1 - y) > B:
                    c = GOLD
            else:
                c = parch[(y - B) % C][(x - B) % C]
                if d == 6:
                    c = mul(c, 0.72)
                elif d == 7:
                    c = mul(c, 0.87)
            px[x, y] = c + (255,)
    # équerres dorées aux coins
    for cx, cy, sx, sy in ((0, 0, 1, 1), (W - 1, 0, -1, 1), (0, H - 1, 1, -1), (W - 1, H - 1, -1, -1)):
        for i in range(1, 7):
            for j in range(1, 7):
                if min(i, j) > 5 or max(i, j) > 6:
                    continue
                if min(i, j) > 3 and max(i, j) > 3:
                    continue
                edge = i == 1 or j == 1
                col = GOLD_HI if edge and (sx > 0 and sy > 0) else (GOLD_LO if max(i, j) == 6 or min(i, j) == 3 else GOLD)
                px[cx + sx * i, cy + sy * j] = col + (255,)
        px[cx + sx * 2, cy + sy * 2] = (70, 46, 20, 255)  # rivet
    save("frame", img, B)


# ------------------------------------------------------------------ zone en creux (listes, textes)
def inset():
    W = H = 24
    B = 3
    C = W - 2 * B
    parch = parchment_tile(C, C, PARCH_DARK, 31)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            tl = (x <= y and x == d) or (y < x and y == d and y <= W - 1 - x)
            base = parch[(y - B) % C][(x - B) % C]
            if d == 0:
                c = (150, 118, 76) if (x == d or y == d) and not (x == W - 1 or y == H - 1) else (248, 234, 202)
            elif d == 1:
                c = mul(base, 0.8 if (x == 1 or y == 1) else 0.98)
            elif d == 2:
                c = mul(base, 0.92 if (x == 2 or y == 2) else 1.0)
            else:
                c = base
            px[x, y] = c + (255,)
    save("inset", img, B)


# ------------------------------------------------------------------ ruban de titre
def ribbon():
    W, H = 64, 18
    L = 10
    C = W - 2 * L
    red = (146, 34, 28)
    cloth = wood_tile(C, H, red, 41, True)
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()

    def body(x, y, base_col, cx):
        if y in (0, H - 1):
            return OUTLINE
        if y in (1, H - 2):
            return mul(base_col, 0.62)
        if y in (3, H - 4):
            return GOLD if (cx % 3) != 2 else mul(GOLD, 0.8)
        f = 1.16 - 0.3 * (y - 2) / (H - 4)
        return mul(base_col, f)

    for y in range(H):
        for x in range(W):
            if L <= x < W - L:
                px[x, y] = body(x, y, cloth[y][(x - L) % C], x) + (255,)
            else:
                e = x if x < L else W - 1 - x  # distance au bout
                notch = 5 - abs(y - (H - 1) / 2) * 0.62
                if e < notch:
                    continue
                if e < notch + 1:
                    px[x, y] = OUTLINE + (255,)
                    continue
                c = body(x, y, mul(red, 0.74), x)
                if e in (L - 2, L - 1):
                    c = mul(c, 0.68 if e == L - 2 else 0.85)
                px[x, y] = c + (255,)
    save("ribbon", img, (L, 4, L, 4))


# ------------------------------------------------------------------ boutons
def button(name, base, outline, light_outline=None):
    W, H = 64, 20
    B = 3
    C = W - 2 * B
    grain = wood_tile(C, H - 2 * B, base, 51, True)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            if d == 0:
                c = outline
            else:
                c = grain[(y - B) % (H - 2 * B)][(x - B) % C]
                if y == 1:
                    c = mul(c, 1.32)
                elif y == 2:
                    c = mul(c, 1.12)
                elif y == H - 2:
                    c = mul(c, 0.66)
                elif y == H - 3:
                    c = mul(c, 0.84)
                if x == 1:
                    c = mul(c, 1.12)
                elif x == W - 2:
                    c = mul(c, 0.8)
                if light_outline and d == 1:
                    c = tuple((a + b) // 2 for a, b in zip(c, light_outline))
            px[x, y] = c + (255,)
    save(name, img, B)


# ------------------------------------------------------------------ onglets
def tab(name, body, bottom_line, seed):
    W, H = 40, 16
    tile = parchment_tile(W, H, body, seed)
    line = (92, 64, 36)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            if (y == 0 and 1 <= x <= W - 2) or (x in (0, W - 1) and y >= 1) or (bottom_line and y == H - 1):
                c = line
            elif y == 0:
                continue
            else:
                c = tile[y][x]
                if y == 1:
                    c = mul(c, 1.06)
                if x == 1:
                    c = mul(c, 1.04)
            px[x, y] = c + (255,)
    save(name, img, (4, 4, 4, 2 if bottom_line else 1))


# ------------------------------------------------------------------ case d'icône
def slot(name, rim):
    W = H = 20
    img = Image.new("RGBA", (W, H))
    px = img.load()
    inner = (56, 40, 26)
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            tl = x == d or y == d
            if d == 0:
                c = OUTLINE
            elif d == 1:
                c = mul(rim, 1.3 if tl else 0.8)
            elif d == 2:
                c = mul(rim, 0.85)
            elif d == 3:
                c = mul(inner, 0.72 if tl else 1.1)
            else:
                c = inner
            px[x, y] = c + (255,)
    save(name, img, 4)


# ------------------------------------------------------------------ jauge
def bar():
    W, H = 12, 6
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            c = OUTLINE if d == 0 else (64, 47, 31) if d == 1 and y == 1 else (52, 38, 25)
            px[x, y] = c + (255,)
    save("bar", img, 1)


# ------------------------------------------------------------------ séparateur et pierre
def divider():
    W, H = 48, 5
    L = 12
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()
    ink = (122, 88, 52, 255)
    light = (250, 238, 210, 170)
    for x in range(W):
        e = min(x, W - 1 - x)
        if e >= 7:
            px[x, 2] = ink
            px[x, 3] = light
    for cx in (3, W - 4):
        for dy in range(-2, 3):
            for dx in range(-2, 3):
                if abs(dx) + abs(dy) <= 2:
                    px[cx + dx, 2 + dy] = ink if abs(dx) + abs(dy) == 2 else (196, 150, 70, 255)
        px[cx, 2] = (240, 206, 116, 255)
    for x in (6, W - 7):
        px[x, 2] = ink
    save("divider", img, (L, 0, L, 0))


def gem():
    img = Image.new("RGBA", (7, 7), (0, 0, 0, 0))
    px = img.load()
    for y in range(7):
        for x in range(7):
            m = abs(x - 3) + abs(y - 3)
            if m == 3:
                px[x, y] = OUTLINE + (255,)
            elif m < 3:
                px[x, y] = (GOLD_HI if x + y <= 5 else GOLD_LO) + (255,)
    px[3, 3] = (255, 240, 180, 255)
    save("gem", img)
    empty = Image.new("RGBA", (7, 7), (0, 0, 0, 0))
    px = empty.load()
    for y in range(7):
        for x in range(7):
            m = abs(x - 3) + abs(y - 3)
            if m == 3:
                px[x, y] = (122, 92, 58, 255)
            elif m < 3:
                px[x, y] = (206, 184, 140, 255)
    save("gem_empty", empty)


# ------------------------------------------------------------------ reliure du journal
def spine():
    W, H = 20, 32
    B = 4
    tile = parchment_tile(W, H - 2 * B, PARCH, 61)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            c = tile[(y - B) % (H - 2 * B)][x]
            s = 1 - 0.42 * math.exp(-((x - 9.5) / 3.6) ** 2)
            c = mul(c, s)
            if x in (9, 10):
                c = mul(c, 0.8)
                if (y - B) % 6 < 3:
                    c = (150, 110, 60)
            px[x, y] = c + (255,)
    save("spine", img, (0, B, 0, B))


# ------------------------------------------------------------------ icônes 9×9
PAL = {
    "o": (40, 26, 14), "y": (226, 180, 64), "Y": (255, 234, 140), "d": (168, 118, 36),
    "r": (196, 38, 34), "R": (240, 108, 96), "b": (160, 104, 52), "B": (206, 152, 88),
    "k": (96, 62, 32), "w": (250, 245, 232), "g": (64, 150, 44), "G": (120, 200, 90),
    "u": (58, 108, 220), "U": (150, 190, 255), "p": (236, 220, 180), "s": (150, 150, 150),
}

ICONS = {
    "icon_coin": ["..ooooo..", ".oYYyyyo.", "oYYyyyyyo", "oYyydyyyo", "oyyydyyyo",
                  "oyyydyydo", "oyyyyyddo", ".oyyyddo.", "..ooooo.."],
    "icon_heart": [".oo...oo.", "oRro.orro", "oRrrorrro", "orrrrrrro", "orrrrrrro",
                   ".orrrrro.", "..orrro..", "...oro...", "....o...."],
    "icon_food": [".........", "..ooooo..", ".oBBBBBo.", "oBbBbBbBo", "obbbbbbbo",
                  "obbbbbbbo", ".okkkkko.", "..ooooo..", "........."],
    "icon_house": ["....o....", "...oro...", "..orrro..", ".orrrrro.", "ooooooooo",
                   ".opppppo.", ".opokopo.", ".opokopo.", ".ooooooo."],
    "icon_quest_new": ["...ooo...", "...oYo...", "...oyo...", "...oyo...", "...oyo...",
                       "...odo...", "...ooo...", "...oyo...", "...ooo..."],
    "icon_quest_ready": ["..ooooo..", ".oYyyyyo.", ".oyooody.", "....oyyo.", "...oyyo..",
                         "...odo...", "...ooo...", "...oyo...", "...ooo..."],
    "icon_quest_active": ["ooooooooo", ".okkkkko.", ".opyyypo.", "..opypo..", "...oyo...",
                          "..opypo..", ".opyyypo.", ".okkkkko.", "ooooooooo"],
    "icon_action": [".........", ".ooooooo.", "owwwwwwwo", "owkwkwkwo", "owwwwwwwo",
                    ".ooowooo.", "...owo...", "...oo....", "........."],
    "icon_check": [".........", ".......oo", "......oGo", ".....ogo.", "oo..ogo..",
                   "oGoogo...", ".oggo....", "..oo.....", "........."],
    "icon_box": [".........", ".ooooooo.", ".opppppo.", ".opppppo.", ".opppppo.",
                 ".opppppo.", ".opppppo.", ".ooooooo.", "........."],
    "icon_mana": ["....o....", "...oUo...", "...oUo...", "..oUuuo..", ".oUuuuuo.",
                  ".ouuuuuo.", ".ouuuuuo.", "..ouuuo..", "...ooo..."],
    "icon_star": ["....o....", "...oyo...", "oooyYyooo", "oyyyYyyyo", ".oyyyyyo.",
                  "..oyyyo..", ".oyyoyyo.", ".oyo.oyo.", ".oo...oo."],
    "icon_crown": [".........", "o...o...o", "oyooyooyo", "oyyyYyyyo", "oyyyyyyyo",
                   "oyrryrryo", "oyyyyyyyo", "ooooooooo", "........."],
    "icon_trust": ["..ooooo..", ".oyyyyyo.", "oyyoyoyyo", "oyyyyyyyo", "oyoyyyoyo",
                   "oyyoooyyo", ".oyyyyyo.", "..ooooo..", "........."],
    "icon_scroll": [".ooooooo.", "oBpppppBo", ".opkkkpo.", ".opppppo.", ".opkkkpo.",
                    ".opppppo.", ".opkkpo..", "oBpppppBo", ".ooooooo."],
    "icon_arrow_up": ["....o....", "...oYo...", "..oyyyo..", ".oyyyyyo.", "ooooyoooo",
                      "...oyo...", "...oyo...", "...odo...", "...ooo..."],
    "icon_cross": [".........", ".oo...oo.", ".oRo.oro.", "..oroRo..", "...oro...",
                   "..oroRo..", ".oro.oro.", ".oo...oo.", "........."],
}


def icons():
    for name, rows in ICONS.items():
        img = Image.new("RGBA", (9, 9), (0, 0, 0, 0))
        px = img.load()
        for y, row in enumerate(rows):
            for x, ch in enumerate(row[:9]):
                if ch in PAL:
                    px[x, y] = PAL[ch] + (255,)
        save(name, img)


if __name__ == "__main__":
    frame()
    inset()
    ribbon()
    button("button", (128, 86, 48), (34, 22, 12))
    button("button_highlighted", (146, 100, 56), (232, 186, 86), (250, 222, 150))
    button("button_disabled", (104, 92, 80), (58, 50, 42))
    tab("tab", (200, 176, 130), True, 71)
    tab("tab_highlighted", (214, 192, 146), True, 72)
    tab("tab_selected", PARCH_DARK, False, 73)
    slot("slot", (104, 68, 38))
    slot("slot_gold", GOLD)
    bar()
    divider()
    gem()
    spine()
    icons()
    print("sprites :", len(list(OUT.glob("*.png"))))
