#!/usr/bin/env python3
"""Importe les éléments d'interface dessinés avec ChatGPT (dossier design/chatgpt/) dans les textures du mod.

Aucune création graphique ici : on découpe, on retire le damier « transparent » peint par ChatGPT, on
retrouve la grille des pixels de l'art et on réduit chaque élément à sa taille réelle en pixel art net.

Usage : python3 tools/import_chatgpt_ui.py
"""
import json
from collections import deque, Counter
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "design/chatgpt"
SPRITES = ROOT / "src/main/resources/assets/colonie/textures/gui/sprites"
GUI = ROOT / "src/main/resources/assets/colonie/textures/gui"


def is_checker(c):
    return min(c[:3]) >= 185 and max(c[:3]) - min(c[:3]) <= 18


def background_mask(im, extra_seeds=()):
    """Pixels du damier joignables depuis les bords (et depuis les germes donnés)."""
    W, H = im.size
    px = im.load()
    seen = bytearray(W * H)
    q = deque([(x, 0) for x in range(W)] + [(x, H - 1) for x in range(W)]
              + [(0, y) for y in range(H)] + [(W - 1, y) for y in range(H)] + list(extra_seeds))
    while q:
        x, y = q.popleft()
        if not (0 <= x < W and 0 <= y < H) or seen[y * W + x] or not is_checker(px[x, y]):
            continue
        seen[y * W + x] = 1
        q.extend(((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)))
    return seen


def find_grid(im, mask, box):
    """Taille et décalage de la grille de pixels de l'art qui rendent les blocs les plus uniformes."""
    x0, y0, x1, y1 = box
    px = im.load()
    W = im.size[0]
    best = None
    for step10 in range(80, 115, 2):
        f = step10 / 10
        for ox in range(0, int(f), 2):
            for oy in range(0, int(f), 2):
                err = n = 0
                by = y0 + oy
                while by + f <= y1 and n < 900:
                    bx = x0 + ox
                    while bx + f <= x1:
                        cx, cy = int(bx + f / 2), int(by + f / 2)
                        c = px[cx, cy]
                        for dx, dy in ((-2, 0), (2, 0), (0, -2), (0, 2)):
                            d = px[cx + dx, cy + dy]
                            err += sum(abs(a - b) for a, b in zip(c, d))
                        n += 1
                        bx += f * 3
                    by += f * 3
                score = err / max(1, n)
                if best is None or score < best[0]:
                    best = (score, f, ox, oy)
    return best[1:]


def extract(im, mask, box, f, ox, oy):
    """Réduit la zone à la grille : chaque pixel = couleur médiane du centre du bloc ; transparent si damier."""
    x0, y0, x1, y1 = box
    px = im.load()
    W = im.size[0]
    cols = int((x1 - x0 - ox) / f)
    rows = int((y1 - y0 - oy) / f)
    out = Image.new("RGBA", (cols, rows), (0, 0, 0, 0))
    o = out.load()
    for j in range(rows):
        for i in range(cols):
            sx = x0 + ox + i * f
            sy = y0 + oy + j * f
            samples, bg = [], 0
            for dy in range(int(f * 0.3), int(f * 0.7) + 1):
                for dx in range(int(f * 0.3), int(f * 0.7) + 1):
                    X, Y = int(sx + dx), int(sy + dy)
                    if mask[Y * W + X]:
                        bg += 1
                    else:
                        samples.append(px[X, Y])
            if not samples or bg > len(samples):
                continue
            samples.sort(key=lambda c: sum(c))
            r, g, b = samples[len(samples) // 2]
            o[i, j] = (r, g, b, 255)
    # retire les lignes / colonnes vides au bord
    bb = out.getbbox()
    return out.crop(bb) if bb else out


def save(name, img, nine=None):
    img.save(SPRITES / f"{name}.png")
    meta = SPRITES / f"{name}.png.mcmeta"
    if nine is not None:
        border = nine if isinstance(nine, int) else {"left": nine[0], "top": nine[1], "right": nine[2], "bottom": nine[3]}
        meta.write_text(json.dumps({"gui": {"scaling": {"type": "nine_slice", "width": img.width,
                                                         "height": img.height, "border": border}}}, indent=2) + "\n")
    elif meta.exists():
        meta.unlink()


# éléments de la planche « kit_choix_classe » : (nom, boîte dans l'image source, germe intérieur à vider, bordures 9-slice)
KIT = [
    ("frame_open", (26, 86, 508, 630), (266, 357), 7),
    ("card", (534, 86, 785, 634), None, 4),
    ("plaque", (816, 75, 1510, 288), None, "plaque"),
    ("hanging_banner", (805, 313, 1089, 721), None, None),
    ("class_ribbon", (1084, 433, 1503, 545), None, (7, 0, 7, 0)),
    ("class_button", (43, 739, 543, 926), None, 3),
    ("info_box", (604, 754, 774, 926), None, 3),
]


def border_auto(img):
    """Épaisseur du bord : jusqu'à la première rangée « intérieure » (couleur du centre) en partant de chaque côté."""
    w, h = img.size
    px = img.load()
    center = px[w // 2, h // 2]

    def close(c):
        return c[3] > 0 and sum(abs(a - b) for a, b in zip(c[:3], center[:3])) < 60

    def scan(points_fn, limit):
        for k in range(limit):
            pts = points_fn(k)
            if sum(1 for p in pts if close(px[p])) > len(pts) * 0.6:
                return k
        return limit // 3

    left = scan(lambda k: [(k, y) for y in range(h // 3, 2 * h // 3)], w // 2)
    right = scan(lambda k: [(w - 1 - k, y) for y in range(h // 3, 2 * h // 3)], w // 2)
    top = scan(lambda k: [(x, k) for x in range(w // 3, 2 * w // 3)], h // 2)
    bottom = scan(lambda k: [(x, h - 1 - k) for x in range(w // 3, 2 * w // 3)], h // 2)
    return left, top, right, bottom


def main():
    kit = Image.open(SRC / "kit_choix_classe.png").convert("RGB")
    seeds = [s for _, _, s, _ in KIT if s]
    mask = background_mask(kit, seeds)
    report = []
    for name, box, seed, nine in KIT:
        f, ox, oy = find_grid(kit, mask, box)
        img = extract(kit, mask, box, f, ox, oy)
        if nine == "auto":
            b = border_auto(img)
            if name == "frame_open":
                b = (max(b), max(b), max(b), max(b))
            nine = b
        elif nine == "plaque":
            ends = img.width * 22 // 100
            nine = (ends, 0, ends, 0)
        elif nine == "ribbon":
            ends = img.width * 16 // 100
            nine = (ends, 0, ends, 0)
        save(name, img, nine)
        report.append(f"{name}: {img.size} grille {f:.1f}px décalage ({ox},{oy}) bords {nine}")
    # fond : recadrage 16:9 (le haut du ciel et le château gardés), légère réduction pour atténuer le JPEG
    bg = Image.open(SRC / "fond_choix_classe.jpg").convert("RGB")
    w, h = bg.size
    ch = w * 9 // 16
    top = min(h - ch, int(h * 0.06))
    bg = bg.crop((0, top, w, top + ch)).resize((w // 2, ch // 2), Image.BOX)
    bg.save(GUI / "class_choice_bg.png")
    report.append(f"class_choice_bg: {bg.size}")
    print("\n".join(report))


if __name__ == "__main__":
    main()
