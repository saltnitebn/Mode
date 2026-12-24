#!/usr/bin/env python3
"""
Termine le toit de la cathédrale : la schématique d'origine n'a que la charpente au-dessus de la nef, du transept
et du chœur. On pose une couverture d'ardoise sur les fermes, dans la pente de chaque pignon, avec le chevet en
croupe ; rien d'existant n'est remplacé (seulement de l'air), et la charpente reste visible de l'intérieur,
éclairée par des lanternes. Les pinacles, qui flottaient, retrouvent leur pied.

    python3 tools/finish_cathedral.py        (sans effet si le toit est déjà posé)
"""
import nbtlib
import numpy as np

PATH = 'src/main/resources/data/colonie/schematics/cathedrale.schem'
AIR = 'minecraft:air'
SLATE = 'minecraft:deepslate_tiles'
WALL = 'minecraft:stone_bricks'
GLASS = 'minecraft:white_stained_glass'
CX, CZ = 34, 58                 # axe de la nef (x) et du transept (z)
NAVE = (11, 47)                 # du pignon de façade à la tour de la croisée
CHOIR = (69, 93)                # de la croisée au chevet
HIP = 85                        # le toit du chœur redescend en croupe à partir d'ici
CROSS_N, CROSS_S = 48, 68       # murs nord et sud de la croisée


def stair(facing, shape='straight'):
    return f'minecraft:deepslate_tile_stairs[facing={facing},half=bottom,shape={shape},waterlogged=false]'


def decode(data):
    out, v, s = [], 0, 0
    for byte in (np.array(data, dtype=np.int16) & 0xff).tolist():
        v |= (byte & 0x7f) << s
        s += 7
        if byte < 0x80:
            out.append(v)
            v = s = 0
    return np.array(out, dtype=np.int32)


def encode(ids):
    out = bytearray()
    for v in ids.tolist():
        while v >= 0x80:
            out.append(v & 0x7f | 0x80)
            v >>= 7
        out.append(v)
    return np.frombuffer(bytes(out), dtype=np.int8)


def main():
    f = nbtlib.load(PATH)
    w, h, l = int(f['Width']), int(f['Height']), int(f['Length'])
    pal = {str(k): int(v) for k, v in f['Palette'].items()}
    if any(k.startswith(SLATE) for k in pal):
        raise SystemExit('le toit est déjà posé')
    a = decode(f['BlockData']).reshape(h, l, w)
    air = pal[AIR]
    glass_below = [v for k, v in pal.items() if k.startswith(GLASS)]
    placed = 0

    def put(x, y, z, block):
        nonlocal placed
        if a[y, z, x] == air:
            a[y, z, x] = pal.setdefault(block, len(pal))
            placed += 1

    def ridge(x, y, z):
        # la verrière du faîte continue là où l'architecte l'avait commencée
        put(x, y, z, GLASS if a[y - 1, z, x] in glass_below else SLATE)

    # nef et chœur : faîte à 33, une marche par bloc jusqu'aux murs (hauteur 24)
    for z in [*range(NAVE[0], NAVE[1] + 1), *range(CHOIR[0], CHOIR[1] + 1)]:
        hip = max(0, z - HIP)
        for x in range(CX - 8, CX + 9):
            side = abs(x - CX)
            y = 33 - max(side, hip)
            up = 'east' if x < CX else 'west'
            if side == 0 and hip == 0:
                ridge(x, y, z)
            elif side > hip:
                put(x, y, z, stair(up))
            elif side == hip:  # arêtier
                put(x, y, z, stair('north', 'outer_right' if x < CX else 'outer_left'))
            else:
                put(x, y, z, stair('north'))
    # le mur de la croisée, entre la pente du toit et la tour
    for z in (CROSS_N, CROSS_S):
        for x in range(CX - 8, CX + 9):
            for y in range(33 - abs(x - CX), 34):
                put(x, y, z, WALL)

    # transept : faîte à 38, jusqu'aux murs (hauteur 29), arrêté par la tour de la croisée
    for z in range(CZ - 8, CZ + 9):
        y = 38 - abs(z - CZ)
        up = 'south' if z < CZ else 'north'
        for sign in (-1, 1):
            for d in range(29, 6, -1):  # du pignon vers la tour
                x = CX + sign * d
                if d < 11 and a[y, z, x] != air:
                    break
                if d < 10 and y <= 34:
                    break
                ridge(x, y, z) if z == CZ else put(x, y, z, stair(up))

    # l'oculus de la tour ouest, vitré comme celui de la tour est
    if a[31, 13, 53] != air and a[31, 13, 15] == air:
        a[31, 13, 15] = a[31, 13, 53]
        placed += 1

    # une lanterne sous chaque ferme, sinon l'intérieur est noir maintenant qu'il est couvert
    lamps = [(CX, z) for z in (21, 26, 31, 36, 41, 45, 75, 80, 85)]
    lamps += [(CX + s * d, CZ) for s in (-1, 1) for d in (14, 19, 24)]
    for x, z in lamps:
        y = next(y for y in range(20, h) if a[y, z, x] != air)
        put(x, y - 1, z, 'minecraft:lantern[hanging=true,waterlogged=false]')

    # les pinacles flottaient : il manquait le pied du poteau, entre l'enclume et la clôture
    post = next(k for k in pal if k.startswith('minecraft:oak_fence['))
    anvils = [v for k, v in pal.items() if k.startswith('minecraft:anvil')]
    for y, z, x in np.argwhere(a == pal[post]):
        if a[y - 2, z, x] in anvils:
            put(x, y - 1, z, post)

    f['Palette'] = nbtlib.Compound({k: nbtlib.Int(v) for k, v in pal.items()})
    f['PaletteMax'] = nbtlib.Int(len(pal))
    f['BlockData'] = nbtlib.ByteArray(encode(a.flatten()))
    f.save(PATH)
    print('écrit', PATH, f'({placed} blocs de toiture)')


if __name__ == '__main__':
    main()
