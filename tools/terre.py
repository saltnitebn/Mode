#!/usr/bin/env python3
"""
Fabrique « La Terre » : la carte du monde réduite et les villes de chaque pays (docs/PAYS.md).

    python3 tools/terre.py carte --monde <dossier world-atlas> --jeu <client.jar ou server.jar 1.21.1>
    python3 tools/terre.py modeles [pays ...] [--apercu]     # capitales et villages, avec l'outil de Nathan

La carte vient de Natural Earth (domaine public), paquet npm « world-atlas » (countries-50m.json).
Il faut numpy, scipy, pillow, pyyaml.
"""
import argparse
import io
import json
import os
import sys
import zipfile

ICI = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(ICI, '..', 'src/main/resources/data/colonie')
TERRE = os.path.join(DATA, 'terre')
CASE = 16          # une case de la carte = 16 blocs
FIN = 4            # sous-cases pour tracer les côtes


def pays():
    with open(os.path.join(TERRE, 'pays.json'), encoding='utf-8') as h:
        return json.load(h)


# ---------------------------------------------------------------- la carte
def polygones(topo):
    """(code ISO, anneaux) de chaque pays du fichier TopoJSON."""
    sx, sy = topo['transform']['scale']
    tx, ty = topo['transform']['translate']
    arcs = []
    for a in topo['arcs']:
        x = y = 0
        pts = []
        for dx, dy in a:
            x += dx
            y += dy
            pts.append((x * sx + tx, y * sy + ty))
        arcs.append(pts)

    def anneau(ids):
        out = []
        for i in ids:
            pts = arcs[i] if i >= 0 else arcs[~i][::-1]
            out += pts[1:] if out else pts
        return out
    for g in topo['objects']['countries']['geometries']:
        polys = [g['arcs']] if g['type'] == 'Polygon' else g.get('arcs', [])
        for p in polys:
            yield int(g.get('id', 0) or 0), [anneau(r) for r in p]


def carte(monde, jeu):
    import numpy as np
    from PIL import Image, ImageDraw
    from scipy import ndimage
    P = pays()
    X, Z = P['projection']['x'], P['projection']['z']
    x0, z0 = X[0][1], Z[0][1]
    W, H = (X[-1][1] - x0) // CASE, (Z[-1][1] - z0) // CASE

    def proj(p):
        x = np.interp(p[0], [a for a, _ in X], [b for _, b in X])
        z = np.interp(-p[1], [-a for a, _ in Z], [b for _, b in Z])
        return (x - x0) / CASE * FIN, (z - z0) / CASE * FIN
    def tracer(d, anneau, couleur):
        """Un contour qui passe la ligne de changement de date est déroulé, puis dessiné des deux côtés de la carte."""
        pts, tour = [], 0
        for i, (lon, lat) in enumerate(anneau):
            if i and abs(lon - anneau[i - 1][0]) > 180:
                tour += 360 if lon < anneau[i - 1][0] else -360
            pts.append((lon + tour, lat))
        for t in (-360, 0, 360):
            q = [proj((a + t, b)) for a, b in pts]
            if len(q) > 2 and max(a for a, _ in q) > min(a for a, _ in q):
                d.polygon(q, fill=couleur)
    im = Image.new('I', (W * FIN, H * FIN), 0)
    d = ImageDraw.Draw(im)
    with open(os.path.join(monde, 'countries-50m.json')) as h:
        for iso, rings in polygones(json.load(h)):
            tracer(d, rings[0], iso or 999)
            for trou in rings[1:]:
                pts = [proj(p) for p in trou]
                if len(pts) > 2:
                    # un pays enclavé (Vatican, Lesotho…) se dessine lui-même ; un lac reste de l'eau
                    d.polygon(pts, fill=0)
        # les enclaves, effacées par les trous de leur voisin, repassent par-dessus
        h.seek(0)
        for iso, rings in polygones(json.load(h)):
            if len(rings) == 1:
                tracer(d, rings[0], iso or 999)
    a = np.array(im)
    terre = a > 0
    # distance à la côte, en blocs : positive sur terre, négative en mer
    sd = (ndimage.distance_transform_edt(terre) - ndimage.distance_transform_edt(~terre)) * CASE / FIN
    sd = sd.reshape(H, FIN, W, FIN).mean((1, 3))
    # racine : précis près de la côte, loin jusqu'à 1 000 blocs
    r = np.clip(128 + np.sign(sd) * np.sqrt(np.abs(sd)) * 4, 0, 255).round().astype(np.uint8)
    # le pays le plus proche (jusqu'au large : une plage n'est pas un no man's land)
    proche = ndimage.distance_transform_edt(~terre, return_distances=False, return_indices=True)
    p = a[proche[0], proche[1]][FIN // 2::FIN, FIN // 2::FIN]
    rgb = np.stack([r, (p >> 8).astype(np.uint8), (p & 255).astype(np.uint8)], -1)
    f = os.path.join(TERRE, 'monde.png')
    Image.fromarray(rgb).save(f, optimize=True)
    print(f, rgb.shape, os.path.getsize(f) // 1024, 'Ko')

    # réglages du relief : ceux du jeu, avec nos continents, notre relief et nos climats
    z = zipfile.ZipFile(jeu)
    if 'META-INF/versions.list' in z.namelist():     # le server.jar en contient un autre
        z = zipfile.ZipFile(io.BytesIO(z.read(next(n for n in z.namelist() if n.startswith('META-INF/versions/') and n.endswith('.jar')))))
    src = 'data/minecraft/worldgen/'
    dossier = os.path.join(DATA, 'worldgen/density_function/terre')
    os.makedirs(dossier, exist_ok=True)

    def ecrire(chemin, obj):
        os.makedirs(os.path.dirname(chemin), exist_ok=True)
        with open(chemin, 'w') as o:
            json.dump(obj, o, separators=(',', ':'))
    for n in z.namelist():
        if n.startswith(src + 'density_function/overworld/') and n.endswith('.json') and '/caves/' not in n:
            t = z.read(n).decode()
            for k in ('continents', 'erosion', 'offset', 'factor', 'depth', 'jaggedness', 'sloped_cheese'):
                t = t.replace(f'"minecraft:overworld/{k}"', f'"colonie:terre/{k}"')
            ecrire(os.path.join(dossier, os.path.basename(n)), json.loads(t))
    bruit = lambda nom, force, canal: {'type': 'minecraft:flat_cache', 'argument': {'type': 'minecraft:add',
        'argument1': {'type': 'minecraft:mul', 'argument1': force, 'argument2': {
            'type': 'minecraft:shifted_noise', 'noise': 'minecraft:' + nom, 'shift_x': 'minecraft:shift_x', 'shift_y': 0,
            'shift_z': 'minecraft:shift_z', 'xz_scale': 0.25, 'y_scale': 0}},
        'argument2': {'type': 'colonie:terre', 'canal': canal}}}
    ecrire(os.path.join(dossier, 'continents.json'), {'type': 'minecraft:flat_cache', 'argument': {'type': 'colonie:terre', 'canal': 'continents'}})
    ecrire(os.path.join(dossier, 'erosion.json'), bruit('erosion', 0.35, 'erosion'))
    t = z.read(src + 'noise_settings/overworld.json').decode()
    for k in ('continents', 'erosion', 'offset', 'factor', 'depth', 'jaggedness', 'sloped_cheese'):
        t = t.replace(f'"minecraft:overworld/{k}"', f'"colonie:terre/{k}"')
    s = json.loads(t)
    s['noise_router']['temperature'] = bruit('temperature', 0.15, 'temperature')
    s['noise_router']['vegetation'] = bruit('vegetation', 0.7, 'vegetation')
    ecrire(os.path.join(DATA, 'worldgen/noise_settings/terre.json'), s)
    reste = json.dumps(s).count('minecraft:overworld/')
    print('réglages écrits ;', reste, 'renvois au jeu (grottes)')


# ---------------------------------------------------------------- les villes
def modeles(ids, apercu):
    sys.path.insert(0, ICI)
    import batir
    batir.charger_outil()
    from mcbuild import ville
    P = pays()
    f = os.path.join(TERRE, 'modeles.json')
    out = json.load(open(f)) if os.path.exists(f) else {}
    poses = []
    coller, placer = ville._coller, ville._placer

    def espion(PP, g, v, *a):      # où l'outil a posé le monument (lu, jamais modifié)
        coins = []

        def note(g2, v2, px, pz):
            coins.append((px, pz, px + v2.size[0], pz + v2.size[2]))
            coller(g2, v2, px, pz)
        ville._coller = note
        try:
            ok = placer(PP, g, v, *a)
        finally:
            ville._coller = coller
        if ok:
            poses.append(coins[0])
        return ok
    ville._placer = espion

    # emprise des bâtiments : l'outil entoure ses villes d'un grand pré, on n'en garde qu'une bande
    from mcbuild import export
    schem = export.schem
    mesure = {}

    def mesurer(v, fichier):
        naturel = ('leaves', 'log', 'grass', 'fern', 'flower', 'poppy', 'dandelion', 'bluet', 'tulip', 'daisy', 'cornflower',
                   'allium', 'lily', 'petals', 'sapling', 'bush', 'lantern', 'fence', 'mushroom', 'orchid', 'azalea', 'air', 'void')
        pts = [(x, z) for (x, y, z), b in v.cells.items() if y > 2 and not any(n in b.name for n in naturel)]
        xs, zs = sorted(p[0] for p in pts), sorted(p[1] for p in pts)
        m = 9
        mesure['zone'] = [max(0, xs[0] - m), max(0, zs[0] - m), min(v.size[0], xs[-1] + 1 + m), min(v.size[2], zs[-1] + 1 + m)]
        return schem(v, fichier)
    export.schem = mesurer

    def faire(nom, demande, monument):
        poses.clear()
        sys.argv = ['batir.py', demande, '--nom', nom, '--installer'] + (['--apercu'] if apercu else [])
        batir.main()
        x0, z0, x1, z1 = mesure['zone']
        e = {'fichier': nom + '.schem', 'zone': [x0, z0, x1, z1]}
        if monument and poses:
            e['monument'] = list(poses[-1])
        out[nom] = e
        print('  ', nom, e)
    for p in P['pays']:
        if ids and p['id'] not in ids:
            continue
        c = p['capitale']
        if 'demande' in c:
            faire('capitale_' + p['id'], c['demande'], True)
        if 'style' in p['villages']:
            for i in range(len(p['villages']['lieux'])):
                faire(f"village_{p['id']}_{i + 1}", f"village {p['villages']['style']} de {13 + i} maisons graine={11 + i + 10 * P['pays'].index(p)}", False)
    with open(f, 'w') as h:
        json.dump(out, h, indent=1)


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    s = ap.add_subparsers(dest='quoi', required=True)
    c = s.add_parser('carte')
    c.add_argument('--monde', required=True)
    c.add_argument('--jeu', required=True)
    m = s.add_parser('modeles')
    m.add_argument('pays', nargs='*')
    m.add_argument('--apercu', action='store_true')
    a = ap.parse_args()
    carte(a.monde, a.jeu) if a.quoi == 'carte' else modeles(a.pays, a.apercu)
