#!/usr/bin/env python3
"""
Convertit une construction en schématique Sponge (.schem v2) lisible par le mod.

Sources :
  monde   DOSSIER_REGION x0 y0 z0 x1 y1 z1 SORTIE.schem   (une boîte prise dans un monde sauvegardé)
  litematic FICHIER.litematic SORTIE.schem              (fichier Litematica, toutes les régions)

Lit les mondes 1.18 et plus récents (y compris le format des palettes de la 26.x). Les blocs inconnus de la
1.21.1 sont remplacés au chargement par le mod (Schematic.java). Dépendance : pip install nbtlib
"""
import io
import math
import os
import sys
import zlib
import gzip

import nbtlib
from nbtlib import Compound, Int, Short, String, List, ByteArray, IntArray


# ------------------------------------------------------------------ blocs

def state_str(p):
    """Un élément de palette (ancien ou nouveau format) en « nom[prop=val,…] »."""
    if isinstance(p, str):
        return str(p)
    if '' in p and 'Name' not in p and 'id' not in p:
        return str(p[''])  # liste mixte des versions récentes : {"": "minecraft:pierre"}
    name = str(p['Name'] if 'Name' in p else p['id'])
    props = p.get('Properties') or p.get('properties')
    if props:
        name += '[' + ','.join(f'{k}={v}' for k, v in sorted(props.items())) + ']'
    return name


def plain(tag):
    """Valeur NBT sans l'enveloppe des listes mixtes ({"": x})."""
    if isinstance(tag, Compound) and len(tag) == 1 and '' in tag:
        return plain(tag[''])
    if isinstance(tag, Compound):
        return Compound({k: plain(v) for k, v in tag.items()})
    if isinstance(tag, List):
        items = [plain(v) for v in tag]
        if items and len({type(v) for v in items}) > 1:
            return tag  # vraiment hétérogène : on laisse tel quel
        return List(items) if items else tag
    return tag


# ------------------------------------------------------------------ monde (régions Anvil)

def chunks(regdir, cx0, cz0, cx1, cz1):
    for fn in os.listdir(regdir):
        if not fn.endswith('.mca'):
            continue
        _, rx, rz, _ = fn.split('.')
        rx, rz = int(rx), int(rz)
        if rx * 32 > cx1 or rx * 32 + 31 < cx0 or rz * 32 > cz1 or rz * 32 + 31 < cz0:
            continue
        d = open(os.path.join(regdir, fn), 'rb').read()
        for i in range(1024):
            off = int.from_bytes(d[i * 4:i * 4 + 3], 'big')
            if off == 0:
                continue
            p = off * 4096
            if p + 5 > len(d):
                continue
            ln = int.from_bytes(d[p:p + 4], 'big')
            comp = d[p + 4]
            raw = d[p + 5:p + 4 + ln]
            try:
                raw = zlib.decompress(raw) if comp == 2 else gzip.decompress(raw) if comp == 1 else raw
                tag = nbtlib.File.parse(io.BytesIO(raw))
            except Exception:
                continue
            cx, cz = int(tag['xPos']), int(tag['zPos'])
            if cx0 <= cx <= cx1 and cz0 <= cz <= cz1:
                yield tag


def indices(n, data):
    if data is None or n == 1:
        return [0] * 4096
    bits = max(4, math.ceil(math.log2(n)))
    per = 64 // bits
    mask = (1 << bits) - 1
    out = []
    for v in data:
        v = int(v) & ((1 << 64) - 1)
        for k in range(per):
            out.append((v >> (k * bits)) & mask)
            if len(out) == 4096:
                return out
    return out + [0] * (4096 - len(out))


def from_world(regdir, x0, y0, z0, x1, y1, z1):
    w, h, l = x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1
    blocks = ['minecraft:air'] * (w * h * l)
    entities = []
    for t in chunks(regdir, x0 >> 4, z0 >> 4, x1 >> 4, z1 >> 4):
        cx, cz = int(t['xPos']) * 16, int(t['zPos']) * 16
        for s in t.get('sections', []):
            bs = s.get('block_states')
            if bs is None:
                continue
            sy = int(s['Y']) * 16
            if sy > y1 or sy + 15 < y0:
                continue
            pal = [state_str(p) for p in bs['palette']]
            idx = indices(len(pal), bs.get('data'))
            for k, i in enumerate(idx):
                x, y, z = cx + k % 16, sy + k // 256, cz + (k // 16) % 16
                if x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1:
                    blocks[((y - y0) * l + (z - z0)) * w + (x - x0)] = pal[i]
        for be in t.get('block_entities', []):
            x, y, z = int(be['x']), int(be['y']), int(be['z'])
            if x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1:
                e = plain(be)
                for k in ('x', 'y', 'z', 'keepPacked'):
                    e.pop(k, None)
                entities.append(((x - x0, y - y0, z - z0), e))
    return w, h, l, blocks, entities


# ------------------------------------------------------------------ Litematica

def from_litematic(path):
    root = nbtlib.load(path)
    regions = root['Regions']
    boxes = []
    for name, r in regions.items():
        pos = r['Position']
        size = r['Size']
        px, py, pz = int(pos['x']), int(pos['y']), int(pos['z'])
        sx, sy, sz = int(size['x']), int(size['y']), int(size['z'])
        # une taille négative veut dire que la région s'étend vers les coordonnées décroissantes
        ox = px + sx + 1 if sx < 0 else px
        oy = py + sy + 1 if sy < 0 else py
        oz = pz + sz + 1 if sz < 0 else pz
        boxes.append((r, ox, oy, oz, abs(sx), abs(sy), abs(sz)))
    mx = min(b[1] for b in boxes); my = min(b[2] for b in boxes); mz = min(b[3] for b in boxes)
    w = max(b[1] + b[4] for b in boxes) - mx
    h = max(b[2] + b[5] for b in boxes) - my
    l = max(b[3] + b[6] for b in boxes) - mz
    blocks = ['minecraft:air'] * (w * h * l)
    entities = []
    for r, ox, oy, oz, sx, sy, sz in boxes:
        pal = [state_str(p) for p in r['BlockStatePalette']]
        bits = max(2, math.ceil(math.log2(len(pal))))
        mask = (1 << bits) - 1
        arr = [int(v) & ((1 << 64) - 1) for v in r['BlockStates']]
        n = sx * sy * sz
        for i in range(n):
            start = i * bits
            a, off = start >> 6, start & 63
            v = arr[a] >> off
            if off + bits > 64:
                v |= arr[a + 1] << (64 - off)
            v &= mask
            x, z, y = i % sx, (i // sx) % sz, i // (sx * sz)
            blocks[((y + oy - my) * l + (z + oz - mz)) * w + (x + ox - mx)] = pal[v]
        for be in r.get('TileEntities', []):
            e = plain(be)
            x, y, z = int(e.pop('x')), int(e.pop('y')), int(e.pop('z'))
            entities.append(((x + ox - mx, y + oy - my, z + oz - mz), e))
    dv = int(root.get('MinecraftDataVersion', 0))
    return w, h, l, blocks, entities, dv


# ------------------------------------------------------------------ écriture

def varint(v):
    out = bytearray()
    while True:
        b = v & 0x7F
        v >>= 7
        if v:
            out.append(b | 0x80)
        else:
            out.append(b)
            return out


def write_schem(path, w, h, l, blocks, entities, data_version):
    palette = {}
    data = bytearray()
    for b in blocks:
        if b not in palette:
            palette[b] = len(palette)
        data += varint(palette[b])
    bes = []
    for (x, y, z), e in entities:
        c = Compound(e)
        bid = str(c.pop('id', String('')))
        c['Id'] = String(bid)
        c['Pos'] = IntArray([Int(x), Int(y), Int(z)])
        bes.append(c)
    root = Compound({
        'Version': Int(2),
        'DataVersion': Int(data_version),
        'Width': Short(w), 'Height': Short(h), 'Length': Short(l),
        'Palette': Compound({k: Int(v) for k, v in palette.items()}),
        'PaletteMax': Int(len(palette)),
        'BlockData': ByteArray(list(int(x if x < 128 else x - 256) for x in data)),
        'BlockEntities': List[Compound](bes),
    })
    nbtlib.File({'Schematic': root}).save(path, gzipped=True)
    print(f'{path} : {w}×{h}×{l}, {len(palette)} sortes de blocs, {len(bes)} blocs avec données')


def main(a):
    if a[0] == 'monde':
        regdir = a[1]
        x0, y0, z0, x1, y1, z1 = (int(v) for v in a[2:8])
        lvl = nbtlib.load(os.path.join(regdir, '..', '..', '..', '..', 'level.dat')) if os.path.exists(
            os.path.join(regdir, '..', '..', '..', '..', 'level.dat')) else None
        dv = int(lvl['Data']['DataVersion']) if lvl is not None else 3955
        w, h, l, blocks, entities = from_world(regdir, x0, y0, z0, x1, y1, z1)
        write_schem(a[8], w, h, l, blocks, entities, dv)
    elif a[0] == 'litematic':
        w, h, l, blocks, entities, dv = from_litematic(a[1])
        write_schem(a[2], w, h, l, blocks, entities, dv or 3955)
    else:
        print(__doc__)


if __name__ == '__main__':
    main(sys.argv[1:])
