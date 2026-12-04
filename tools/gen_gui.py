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


# Les éléments de l'écran de choix de classe (cadre, cartes, plaque, bannière, ruban, bouton, encart, décor)
# viennent des maquettes ChatGPT : voir tools/import_chatgpt_ui.py.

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
    print("sprites :", len(list(OUT.glob("*.png"))))
