#!/usr/bin/env python3
"""Génère les sprites d'interface du mod (style médiéval : parchemin, bois sombre, dorures).

Usage : python3 tools/gen_gui.py
Sortie : src/main/resources/assets/colonie/textures/gui/sprites/*.png (+ .mcmeta « nine_slice »).
Les textures de bord et de centre sont raccordables (bruit périodique), car Minecraft les répète.
Les couleurs viennent de la palette de src/main/java/fr/colonie/client/ColonieTheme.java (source unique).
"""
import json
import re
import math
import random
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/colonie/textures/gui/sprites"
OUT.mkdir(parents=True, exist_ok=True)



def clamp(v):
    return max(0, min(255, int(round(v))))


def mul(c, f):
    return tuple(clamp(v * f) for v in c[:3])


def mix(a, b, t):
    return tuple(clamp(a[i] * (1 - t) + b[i] * t) for i in range(3))


def load_palette():
    """Lit le bloc « PALETTE » de ColonieTheme.java : NOM = 0xAARRGGBB."""
    src = (ROOT / "src/main/java/fr/colonie/client/ColonieTheme.java").read_text(encoding="utf-8")
    block = src.split("// PALETTE")[1].split("// FIN PALETTE")[0]
    return {n: tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))
            for n, h in re.findall(r"int (\w+) = 0x[0-9A-Fa-f]{2}([0-9A-Fa-f]{6});", block)}


P = load_palette()
WHITE = (255, 255, 255)
OUTLINE = P["DEEP"]
PARCH = P["PARCHMENT"]
PARCH_DARK = mul(PARCH, 0.93)
WOOD = mix(P["DARK_WOOD"], P["LEATHER"], 0.22)  # un peu de grain visible
LEATHER = P["LEATHER"]
GOLD = P["OLD_GOLD"]
GOLD_HI = mix(GOLD, WHITE, 0.35)
GOLD_LO = mul(GOLD, 0.7)
METAL = mix(mix(P["DEEP"], PARCH, 0.42), (128, 128, 128), 0.5)  # fer patiné des bordures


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
        px[cx + sx * 2, cy + sy * 2] = OUTLINE + (255,)  # rivet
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
                c = mul(LEATHER, 1.1) if (x == d or y == d) and not (x == W - 1 or y == H - 1) else mix(PARCH, WHITE, 0.45)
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
    red = mix(P["DARK_WOOD"], P["LEATHER"], 0.35)  # bannière de bois sombre (le rouge est réservé au danger)
    cloth = wood_tile(C, H, red, 41, True)
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()

    def body(x, y, base_col, cx):
        if y in (0, H - 1):
            return OUTLINE
        if y in (1, H - 2):
            return mul(base_col, 0.62)
        if y in (2, H - 3):
            return GOLD if (cx % 3) != 2 else GOLD_LO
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
def button(name, base, metal, rivet):
    """Planche de bois sculptée (rainure intérieure), cerclage de métal, rivets aux coins."""
    W, H = 64, 20
    B = 3
    C = W - 2 * B
    grain = wood_tile(C, H - 2 * B, base, 51, True)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            tl = (x == d or y == d) and not (x == W - 1 - d or y == H - 1 - d)
            if d == 0:
                c = OUTLINE
            elif d == 1:
                c = mul(metal, 1.3 if tl else 0.78)
            elif d == 2:
                c = mul(grain[(y - B) % (H - 2 * B)][(x - B) % C], 0.62 if tl else 1.25)  # rainure sculptée
            else:
                c = grain[(y - B) % (H - 2 * B)][(x - B) % C]
                if y == 3:
                    c = mul(c, 1.1)
                elif y == H - 4:
                    c = mul(c, 0.86)
            px[x, y] = c + (255,)
    for cx, cy in ((1, 1), (W - 2, 1), (1, H - 2), (W - 2, H - 2)):
        px[cx, cy] = rivet + (255,)
    save(name, img, B)


# ------------------------------------------------------------------ onglets
def tab(name, body, bottom_line, seed, top=None):
    W, H = 40, 16
    tile = parchment_tile(W, H, body, seed)
    line = mul(LEATHER, 0.8)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            if top and y in (0, 1) and 1 <= x <= W - 2:
                c = top if y == 0 else mix(top, body, 0.5)  # filet doré de l'onglet choisi
            elif (y == 0 and 1 <= x <= W - 2) or (x in (0, W - 1) and y >= 1) or (bottom_line and y == H - 1):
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
    inner = mix(P["DEEP"], P["DARK_WOOD"], 0.6)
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
            c = OUTLINE if d == 0 else mul(P["DARK_WOOD"], 1.25) if d == 1 and y == 1 else P["DARK_WOOD"]
            px[x, y] = c + (255,)
    save("bar", img, 1)


# ------------------------------------------------------------------ séparateur et pierre
def divider():
    W, H = 48, 5
    L = 12
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()
    ink = mul(LEATHER, 1.05) + (255,)
    light = mix(PARCH, WHITE, 0.6) + (170,)
    for x in range(W):
        e = min(x, W - 1 - x)
        if e >= 7:
            px[x, 2] = ink
            px[x, 3] = light
    for cx in (3, W - 4):
        for dy in range(-2, 3):
            for dx in range(-2, 3):
                if abs(dx) + abs(dy) <= 2:
                    px[cx + dx, 2 + dy] = ink if abs(dx) + abs(dy) == 2 else GOLD + (255,)
        px[cx, 2] = GOLD_HI + (255,)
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
    px[3, 3] = mix(GOLD_HI, WHITE, 0.4) + (255,)
    save("gem", img)
    empty = Image.new("RGBA", (7, 7), (0, 0, 0, 0))
    px = empty.load()
    for y in range(7):
        for x in range(7):
            m = abs(x - 3) + abs(y - 3)
            if m == 3:
                px[x, y] = mul(LEATHER, 1.05) + (255,)
            elif m < 3:
                px[x, y] = mul(PARCH, 0.93) + (255,)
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
                    c = mul(LEATHER, 1.15)
            px[x, y] = c + (255,)
    save("spine", img, (0, B, 0, B))


# ------------------------------------------------------------------ icônes 9×9
PAL = {
    "o": OUTLINE, "y": mix(GOLD, WHITE, 0.15), "Y": mix(GOLD, WHITE, 0.55), "d": GOLD_LO,
    "r": P["DANGER"], "R": mix(P["DANGER"], WHITE, 0.4), "b": mix(LEATHER, WHITE, 0.15), "B": mix(LEATHER, WHITE, 0.4),
    "k": P["DARK_WOOD"], "w": mix(PARCH, WHITE, 0.7), "g": mul(P["TRUST"], 0.8), "G": mix(P["TRUST"], WHITE, 0.3),
    "u": P["XP"], "U": mix(P["XP"], WHITE, 0.45), "p": mix(PARCH, WHITE, 0.25), "s": METAL,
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


# ================================================================== écran de choix de classe

def frame_open():
    """Cadre de bois et d'or au centre transparent (le décor se voit dedans)."""
    W = H = 64
    B = 10
    wood_h = wood_tile(W - 2 * B, 6, WOOD, 121, True)
    wood_v = wood_tile(6, H - 2 * B, WOOD, 122, False)
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            tl = min(x, y) == d
            if d >= B:
                continue
            if d == 0 or d == B - 1:
                c = OUTLINE
            elif d <= 6:
                if min(y, H - 1 - y) <= min(x, W - 1 - x):
                    c = wood_h[d - 1][(x - B) % (W - 2 * B)]
                else:
                    c = wood_v[(y - B) % (H - 2 * B)][d - 1]
                c = mul(c, 1.35 if d == 1 and tl else 0.8 if d == 6 else 1.0)
            else:
                c = GOLD_HI if tl else GOLD_LO if d == 8 else GOLD
            px[x, y] = c + (255,)
    for cx, cy, sx, sy in ((0, 0, 1, 1), (W - 1, 0, -1, 1), (0, H - 1, 1, -1), (W - 1, H - 1, -1, -1)):
        for i in range(1, 9):
            for j in range(1, 9):
                if min(i, j) <= 3 and max(i, j) <= 8:
                    px[cx + sx * i, cy + sy * j] = (GOLD_HI if min(i, j) == 1 else GOLD if max(i, j) < 8 else GOLD_LO) + (255,)
        px[cx + sx * 2, cy + sy * 2] = OUTLINE + (255,)
    save("frame_open", img, B)


def card():
    """Carte de classe : parchemin, bordure de bois sombre, clous dorés."""
    W, H = 32, 48
    B = 5
    parch = parchment_tile(W - 2 * B, H - 2 * B, mul(PARCH, 0.97), 131)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            tl = min(x, y) == d
            if d == 0:
                c = OUTLINE
            elif d <= 2:
                c = mul(WOOD, 1.4 if d == 1 and tl else 1.0)
            elif d == 3:
                c = GOLD_LO
            else:
                c = parch[(y - B) % (H - 2 * B)][(x - B) % (W - 2 * B)]
                if d == 4:
                    c = mul(c, 0.82)
            px[x, y] = c + (255,)
    for cx, cy in ((2, 2), (W - 3, 2), (2, H - 3), (W - 3, H - 3)):
        px[cx, cy] = GOLD_HI + (255,)
    save("card", img, B)


def tintable(name, kind):
    """Ruban et bouton en gris clair, teintés en jeu à la couleur de chaque classe."""
    if kind == "ribbon":
        W, H, L = 48, 16, 8
        img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        px = img.load()
        for y in range(H):
            for x in range(W):
                e = min(x, W - 1 - x)
                notch = 4 - abs(y - (H - 1) / 2) * 0.5
                if e < L and e < notch:
                    continue
                if y in (0, H - 1) or (e < L and e < notch + 1):
                    c = (40, 40, 40)
                elif y in (1, H - 2):
                    c = GOLD
                else:
                    f = 1.0 - 0.28 * (y - 2) / (H - 4)
                    c = mul((236, 236, 236), f * (0.8 if e < L else 1.0))
                    if e in (L - 1, L):
                        c = mul(c, 0.7)
                px[x, y] = c + (255,)
        save(name, img, (L + 1, 3, L + 1, 3))
    else:
        W, H, B = 48, 20, 3
        grain = wood_tile(W - 2 * B, H - 2 * B, (220, 220, 220), 141, True)
        img = Image.new("RGBA", (W, H))
        px = img.load()
        for y in range(H):
            for x in range(W):
                d = min(x, y, W - 1 - x, H - 1 - y)
                tl = (x == d or y == d) and not (x == W - 1 - d or y == H - 1 - d)
                if d == 0:
                    c = (24, 24, 24)
                elif d == 1:
                    c = GOLD_HI if tl else GOLD_LO
                elif d == 2:
                    c = mul(grain[(y - B) % (H - 2 * B)][(x - B) % (W - 2 * B)], 0.6 if tl else 1.15)
                else:
                    c = grain[(y - B) % (H - 2 * B)][(x - B) % (W - 2 * B)]
                    c = mul(c, 1.08 - 0.25 * (y - 3) / (H - 6))
                px[x, y] = c + (255,)
        save(name, img, B)


def plaque():
    """Plaque de bois clair en parchemin roulé, pour le grand titre."""
    W, H, L, T = 96, 40, 18, 8
    body = parchment_tile(W - 2 * L, H - 2 * T, mul(PARCH, 1.02), 151)
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()
    for y in range(H):
        for x in range(W):
            e = min(x, W - 1 - x)
            ey = min(y, H - 1 - y)
            if e < L:
                # rouleaux aux extrémités
                inner = 3 <= y <= H - 4
                if not inner or e < 2:
                    if e >= 4 and 1 <= y <= H - 2 and (y < 3 or y > H - 4):
                        px[x, y] = mul(LEATHER, 0.8) + (255,)
                    continue
                roll = e < 9
                if roll:
                    f = 0.62 + 0.5 * math.sin(math.pi * (e - 2) / 7)
                    c = mul(mix(PARCH, LEATHER, 0.35), f)
                    if e == 2 or e == 8:
                        c = OUTLINE
                else:
                    c = body[(y - T) % (H - 2 * T)][0]
                    if ey <= 4:
                        c = OUTLINE if ey == 3 else mul(c, 0.8)
                px[x, y] = c + (255,)
                continue
            if ey < 3:
                continue
            if ey == 3:
                c = OUTLINE
            elif ey == 4:
                c = GOLD_LO
            else:
                c = body[(y - T) % (H - 2 * T)][(x - L) % (W - 2 * L)]
                if ey == 5:
                    c = mul(c, 0.85)
            px[x, y] = c + (255,)
    save("plaque", img, (L, 0, L, 0))


def hanging_banner():
    """Bannière rouge suspendue, croix dorée (décor)."""
    W, H = 24, 60
    red = (138, 30, 30)
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()
    for x in range(W):
        px[x, 0] = OUTLINE + (255,)
        px[x, 1] = mul(LEATHER, 1.2) + (255,)
        px[x, 2] = LEATHER + (255,)
        px[x, 3] = OUTLINE + (255,)
    for y in range(4, H):
        for x in range(2, W - 2):
            tail = y > H - 10 and abs(x - (W - 1) / 2) < (y - (H - 10)) * 1.2
            if tail:
                continue
            c = mul(red, 0.85 + 0.25 * math.sin(x * 0.55) * 0.5)
            if x in (2, W - 3):
                c = GOLD_LO
            elif x in (3, W - 4):
                c = GOLD
            px[x, y] = c + (255,)
    cx, cy = W // 2, 22
    for i in range(-7, 8):
        for t in (-1, 0):
            px[cx + t, cy + i] = (GOLD_HI if t else GOLD) + (255,)
            px[cx + i, cy - 3 + t] = (GOLD_HI if t else GOLD) + (255,)
    for dx, dy in ((-2, -5), (1, -5), (-2, -1), (1, -1)):
        px[cx + dx, cy + dy] = GOLD_LO + (255,)
    save("hanging_banner", img)


def info_box():
    """Encart sombre bordé d'or (messages)."""
    W = H = 16
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            d = min(x, y, W - 1 - x, H - 1 - y)
            tl = min(x, y) == d
            c = OUTLINE if d == 0 else (GOLD_HI if tl else GOLD_LO) if d == 1 else mix(P["DEEP"], P["DARK_WOOD"], 0.55)
            px[x, y] = c + ((255,) if d <= 1 else (235,))
    save("info_box", img, 3)


def class_background():
    """Décor de l'écran de choix : crépuscule, montagnes, château, forêt de blocs, prairie."""
    W, H = 480, 270
    r = random.Random(77)
    img = Image.new("RGBA", (W, H))
    px = img.load()
    stops = [(0, (44, 34, 78)), (0.35, (112, 66, 118)), (0.6, (206, 104, 96)), (0.78, (244, 160, 92)), (1.0, (250, 200, 120))]
    horizon = 170

    def sky(y):
        t = y / horizon
        for (a, ca), (b, cb) in zip(stops, stops[1:]):
            if a <= t <= b:
                return mix(ca, cb, (t - a) / (b - a))
        return stops[-1][1]

    for y in range(H):
        for x in range(W):
            px[x, y] = sky(min(y, horizon)) + (255,)
    # soleil et halo
    sx, sy = 300, 158
    for y in range(90, horizon + 1):
        for x in range(200, 400):
            d = math.hypot(x - sx, (y - sy) * 1.2)
            if d < 70:
                c = px[x, y][:3]
                px[x, y] = mix(c, (255, 226, 150), max(0.0, 1 - d / 70) ** 2 * 0.8) + (255,)
            if d < 13:
                px[x, y] = (255, 236, 178, 255)
    # nuages en traits de pixels
    for _ in range(26):
        cy = r.randint(18, 120)
        cx = r.randint(-40, W)
        ln = r.randint(30, 110)
        col = mix(sky(cy), (255, 190, 170) if cy > 60 else (170, 120, 170), 0.45)
        for k in range(ln):
            for t in range(r.randint(2, 4)):
                xx = cx + k + t * 3
                if 0 <= xx < W and 0 <= cy + t < H:
                    px[xx, cy + t] = col + (255,)
    # montagnes lointaines
    def ridge(base, amp, freq, seed, col):
        rr = random.Random(seed)
        ph = [rr.uniform(0, 6.28) for _ in range(3)]
        for x in range(W):
            h = base - amp * (0.5 * math.sin(x * freq + ph[0]) + 0.3 * math.sin(x * freq * 2.3 + ph[1]) + 0.2 * math.sin(x * freq * 5.1 + ph[2]))
            h = int(h) // 3 * 3
            for y in range(max(0, h), H):
                px[x, y] = col + (255,)
    ridge(150, 34, 0.018, 1, (120, 78, 120))
    ridge(165, 22, 0.03, 2, (92, 58, 96))
    # château sur sa colline (à droite)
    hill = (70, 48, 70)
    for x in range(250, W):
        top = int(150 + ((x - 360) / 80.0) ** 2 * 6)
        for y in range(max(0, top), H):
            px[x, y] = hill + (255,)
    castle = (58, 40, 62)
    lit = (255, 196, 96)

    def rect(x0, y0, x1, y1, col):
        for y in range(y0, y1):
            for x in range(x0, x1):
                if 0 <= x < W and 0 <= y < H:
                    px[x, y] = col + (255,)

    def tower(x0, w, top, crenel=True, roof=False):
        rect(x0, top, x0 + w, 160, castle)
        if crenel:
            for k in range(x0, x0 + w, 4):
                rect(k, top - 3, k + 2, top, castle)
        if roof:
            n = w // 2 + 2
            for i in range(n):
                rect(x0 - 1 + i, top - 2 - i * 2, x0 + w + 1 - i, top - i * 2, (74, 42, 58))
        for k in range(top + 8, 152, 12):
            if r.random() < 0.6:
                rect(x0 + w // 2 - 1, k, x0 + w // 2 + 1, k + 3, lit)

    rect(312, 118, 418, 160, castle)
    for k in range(312, 418, 5):
        rect(k, 114, k + 3, 118, castle)
    tower(300, 14, 96, roof=True)
    tower(334, 18, 70, roof=True)
    tower(362, 12, 88)
    tower(392, 16, 80, roof=True)
    tower(420, 12, 100)
    for k in range(320, 410, 9):
        if r.random() < 0.7:
            rect(k, 128, k + 2, 132, lit)
    # forêt de blocs (deux plans)
    def forest(base, size, col, seed, dens):
        rr = random.Random(seed)
        x = -size
        while x < W:
            h = rr.randint(2, 5)
            top = base - h * size
            pine = rr.random() < 0.5
            for lvl in range(h):
                ww = (h - lvl) * size // 2 + size if pine else size * 2 + (size if 0 < lvl < h - 1 else 0)
                y0 = top + lvl * size
                c = mul(col, 0.9 + 0.2 * rr.random())
                rect(x + size - ww // 2, y0, x + size + ww // 2, y0 + size, c)
            rect(x + size - 2, base - size // 2, x + size + 2, base + 2, (54, 36, 26))
            x += int(size * dens) + rr.randint(0, size)
    forest(190, 8, (40, 70, 52), 5, 1.6)
    forest(206, 10, (34, 62, 40), 6, 1.4)
    # prairie et chemin
    for y in range(200, H):
        for x in range(W):
            g = (74, 112, 50) if (x // 4 + y // 4) % 5 else (64, 100, 44)
            if y < 204:
                g = (88, 128, 60)
            px[x, y] = mul(g, 0.75 + 0.25 * (y - 200) / 70) + (255,)
    for y in range(204, H):
        half = 6 + (y - 204) * 0.9
        cx = 240 + (y - 204) * 0.4
        for x in range(int(cx - half), int(cx + half)):
            if 0 <= x < W:
                stone = (128, 116, 100) if ((x // 5) + (y // 4)) % 3 else (104, 94, 82)
                px[x, y] = mul(stone, 0.75 + 0.25 * (y - 204) / 66) + (255,)
    out = ROOT / "src/main/resources/assets/colonie/textures/gui/class_choice_bg.png"
    img.convert("RGB").save(out)


if __name__ == "__main__":
    frame()
    inset()
    ribbon()
    button("button", LEATHER, METAL, GOLD)
    button("button_highlighted", mul(LEATHER, 1.12), GOLD, GOLD_HI)
    button("button_disabled", mix(LEATHER, (110, 104, 98), 0.65), mul(METAL, 0.8), mul(METAL, 0.9))
    tab("tab", mul(PARCH, 0.86), True, 71)
    tab("tab_highlighted", mul(PARCH, 0.93), True, 72)
    tab("tab_selected", PARCH_DARK, False, 73, GOLD)
    slot("slot", LEATHER)
    slot("slot_gold", GOLD)
    bar()
    divider()
    gem()
    spine()
    icons()
    frame_open()
    card()
    tintable("class_ribbon", "ribbon")
    tintable("class_button", "button")
    plaque()
    hanging_banner()
    info_box()
    class_background()
    print("sprites :", len(list(OUT.glob("*.png"))))
