#!/usr/bin/env python3
"""Génère les textures du mod (blocs + peaux des colons).

Usage : python3 tools/gen_textures.py <client.jar de Minecraft 1.21.1>
Le jar sert uniquement à extraire la peau de Steve pour la recolorer.
"""
import io
import random
import sys
import zipfile
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/colonie/textures"
(ASSETS / "block").mkdir(parents=True, exist_ok=True)
(ASSETS / "entity").mkdir(parents=True, exist_ok=True)

rng = random.Random(42)


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c)


def noisy(base, amount=0.07):
    return shade(base, 1 + rng.uniform(-amount, amount))


# ---------------------------------------------------------------- planches
PLANK = (181, 137, 84)
PLANK_DARK = (140, 100, 58)


def planks():
    img = Image.new("RGB", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = noisy(PLANK)
        if y % 4 == 3:
            for x in range(16):
                px[x, y] = noisy(PLANK_DARK, 0.04)
    for row in range(4):
        seam = (row * 7 + 3) % 16
        for y in range(row * 4, row * 4 + 3):
            px[seam, y] = noisy(PLANK_DARK, 0.04)
    return img


def roof(base=(110, 70, 42)):
    img = Image.new("RGB", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = noisy(base, 0.06)
        if y % 4 == 3:
            for x in range(16):
                px[x, y] = shade(base, 0.7)
    for row in range(4):
        off = 4 if row % 2 else 0
        for x in range(off, 16, 8):
            for y in range(row * 4, row * 4 + 3):
                px[x, y] = shade(base, 0.72)
    return img


def bricks(base=(150, 60, 45), mortar=(205, 195, 185)):
    img = Image.new("RGB", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = noisy(base, 0.08)
    for y in range(16):
        if y % 4 == 3:
            for x in range(16):
                px[x, y] = mortar
    for row in range(4):
        off = 4 if row % 2 else 0
        for x in range(off, 16, 8):
            for y in range(row * 4, row * 4 + 3):
                px[x, y] = mortar
    return img


def set_pixels(img, pts, color):
    px = img.load()
    for x, y in pts:
        if 0 <= x < 16 and 0 <= y < 16:
            px[x, y] = color


def sign_board(img):
    """Petit panneau sombre au centre pour poser un symbole."""
    d = ImageDraw.Draw(img)
    d.rectangle([3, 2, 12, 11], fill=(70, 48, 30))
    d.rectangle([4, 3, 11, 10], fill=(222, 200, 150))


def symbol_axe(img):
    brown = (110, 72, 38)
    steel = (150, 156, 165)
    dark = (95, 100, 110)
    set_pixels(img, [(5, 9), (6, 8), (7, 7), (8, 6), (9, 5)], brown)
    set_pixels(img, [(8, 4), (9, 4), (10, 4), (8, 5), (10, 5), (10, 6), (9, 6)], steel)
    set_pixels(img, [(8, 3), (9, 3), (10, 7)], dark)


def symbol_pickaxe(img):
    brown = (110, 72, 38)
    steel = (150, 156, 165)
    set_pixels(img, [(5, 9), (6, 8), (7, 7), (8, 6), (9, 5)], brown)
    set_pixels(img, [(5, 5), (6, 4), (7, 4), (8, 4), (9, 4), (10, 4), (11, 5), (11, 6), (5, 6)], steel)


def symbol_wheat(img):
    stalk = (96, 130, 40)
    grain = (214, 170, 40)
    set_pixels(img, [(7, y) for y in range(5, 11)], stalk)
    set_pixels(img, [(7, 4), (6, 5), (8, 5), (6, 7), (8, 7), (5, 6), (9, 6)], grain)


def symbol_anvil(img):
    iron = (90, 92, 100)
    light = (140, 142, 150)
    set_pixels(img, [(x, 5) for x in range(4, 12)] + [(x, 6) for x in range(5, 11)], light)
    set_pixels(img, [(7, 7), (8, 7), (7, 8), (8, 8)], iron)
    set_pixels(img, [(x, 9) for x in range(5, 11)], iron)


def symbol_bread(img):
    crust = (176, 112, 40)
    top = (214, 160, 70)
    set_pixels(img, [(x, 7) for x in range(5, 11)] + [(x, 8) for x in range(4, 12)], crust)
    set_pixels(img, [(x, 6) for x in range(6, 10)] + [(6, 7), (9, 7)], top)


def symbol_shield(img):
    blue = (50, 80, 170)
    rim = (150, 150, 160)
    for y in range(4, 10):
        w = 3 if y < 8 else (2 if y == 8 else 1)
        set_pixels(img, [(x, y) for x in range(8 - w, 8 + w)], blue)
    set_pixels(img, [(4, 4), (11, 4), (7, 10), (8, 10)], rim)


def symbol_hammer(img):
    brown = (110, 72, 38)
    steel = (150, 156, 165)
    set_pixels(img, [(5, 10), (6, 9), (7, 8), (8, 7)], brown)
    set_pixels(img, [(8, 4), (9, 4), (10, 4), (8, 5), (9, 5), (10, 5), (9, 6), (11, 5)], steel)


def front_hut(symbol):
    img = planks()
    # porte
    d = ImageDraw.Draw(img)
    d.rectangle([5, 7, 10, 15], fill=(88, 58, 32))
    d.rectangle([6, 8, 9, 15], fill=(110, 74, 42))
    d.point([9, 12], fill=(220, 190, 80))
    # enseigne au-dessus de la porte
    d.rectangle([4, 1, 11, 6], fill=(70, 48, 30))
    d.rectangle([5, 2, 10, 5], fill=(222, 200, 150))
    # le symbole est dessiné en 16x16 puis recadré dans l'enseigne
    sign = Image.new("RGB", (16, 16), (222, 200, 150))
    symbol(sign)
    crop = sign.crop((5, 3, 11, 9)).resize((6, 4), Image.NEAREST)
    img.paste(crop, (5, 2))
    return img


def front_town_hall():
    img = bricks()
    d = ImageDraw.Draw(img)
    # porte en arche
    d.rectangle([5, 6, 10, 15], fill=(80, 52, 28))
    d.rectangle([6, 5, 9, 5], fill=(80, 52, 28))
    d.rectangle([6, 7, 9, 15], fill=(112, 76, 42))
    d.line([8, 7, 8, 15], fill=(80, 52, 28))
    d.point([7, 12], fill=(230, 200, 80))
    d.point([9, 12], fill=(230, 200, 80))
    # fenêtres
    for wx in (1, 12):
        d.rectangle([wx, 7, wx + 2, 10], fill=(60, 40, 25))
        d.rectangle([wx + 1 - 0, 8, wx + 1, 9], fill=(150, 200, 230))
    # fanion doré
    d.rectangle([6, 1, 9, 3], fill=(225, 185, 40))
    d.point([7, 2], fill=(180, 40, 40))
    d.point([8, 2], fill=(180, 40, 40))
    return img


def save(img, name):
    img.save(ASSETS / "block" / name)
    print("block", name)


def stone(base=(125, 125, 125)):
    img = Image.new("RGB", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = noisy(base, 0.08)
    return img


def cemetery_front():
    img = stone()
    d = ImageDraw.Draw(img)
    d.rectangle([7, 2, 8, 13], fill=(60, 60, 64))
    d.rectangle([4, 5, 11, 6], fill=(60, 60, 64))
    return img


random.seed(1)
save(planks(), "hut_side.png")
save(stone(), "cemetery_side.png")
save(cemetery_front(), "cemetery_front.png")
save(stone((110, 110, 115)), "grave.png")
save(roof(), "hut_top.png")
save(front_hut(symbol_axe), "hut_lumberjack_front.png")
save(front_hut(symbol_pickaxe), "hut_miner_front.png")
save(front_hut(symbol_wheat), "hut_farmer_front.png")
save(front_hut(symbol_anvil), "hut_smith_front.png")
save(front_hut(symbol_bread), "hut_cook_front.png")
save(front_hut(symbol_shield), "hut_guard_front.png")
save(front_hut(symbol_hammer), "hut_builder_front.png")
save(bricks(), "town_hall_side.png")
save(roof((72, 78, 96)), "town_hall_top.png")
save(front_town_hall(), "town_hall_front.png")

# ---------------------------------------------------------------- peaux
if len(sys.argv) < 2:
    print("Pas de client.jar fourni : peaux des colons ignorées.")
    sys.exit(0)

with zipfile.ZipFile(sys.argv[1]) as z:
    steve = Image.open(io.BytesIO(z.read("assets/minecraft/textures/entity/player/wide/steve.png"))).convert("RGBA")


def tint(src, shirt, pants):
    out = src.copy()
    px = out.load()
    for y in range(out.height):
        for x in range(out.width):
            r, g, b, a = px[x, y]
            if a == 0 or b <= r:
                continue
            lum = (r + g + b) / (3 * 110.0)
            target = shirt if g >= 0.75 * b else pants
            px[x, y] = tuple(max(0, min(255, int(v * lum))) for v in target) + (a,)
    return out


SKINS = {
    "colonist": ((200, 190, 170), (90, 70, 50)),
    "colonist_lumberjack": ((190, 40, 40), (70, 55, 40)),
    "colonist_miner": ((225, 140, 30), (70, 70, 80)),
    "colonist_farmer": ((110, 150, 50), (130, 100, 60)),
    "colonist_smith": ((70, 70, 75), (95, 60, 35)),
    "colonist_cook": ((235, 235, 225), (120, 120, 130)),
    "colonist_guard": ((50, 80, 170), (150, 150, 160)),
    "colonist_builder": ((220, 180, 40), (110, 80, 50)),
}
for name, (shirt, pants) in SKINS.items():
    tint(steve, shirt, pants).save(ASSETS / "entity" / f"{name}.png")
    print("entity", name)
