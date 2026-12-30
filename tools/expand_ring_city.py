#!/usr/bin/env python3
"""
Agrandit la ville ronde pour y loger la cathédrale au centre (ville du pape).

Les pâtés de maisons sont déplacés en entier (jamais coupés), écartés du centre jusqu'à laisser la place
de la cathédrale et de son parvis ; les murailles sont élargies au même rayon (les portes et les tours
gardent leur forme, le mur entre elles suit le nouveau cercle). Les rues sont refaites : grandes avenues
des quatre portes jusqu'au parvis, rue qui longe les remparts, ruelles autour des maisons.

Entrée : data/colonie/schematics/ring_city.schematic (ancien format MCEdit)
Sortie : data/colonie/schematics/ring_city_grande.schematic (même format), et un aperçu vu du ciel.

    python3 tools/expand_ring_city.py [apercu.png]
"""
import math
import sys

import nbtlib
import numpy as np
from scipy import ndimage

SRC = 'src/main/resources/data/colonie/schematics/ring_city.schematic'
DST = 'src/main/resources/data/colonie/schematics/ring_city_grande.schematic'

G = 12          # niveau du sol de la ville
C = 66          # centre de la ville (colonne)
WALL_IN, WALL_OUT = 59.5, 62.6   # le mur d'enceinte (rayon)
# la cathédrale (largeur x, longueur z), centrée ; parvis tout autour
CATH_W, CATH_L = 69, 110
PLAZA = 5
# la cathédrale est reculée vers le sud (même décalage que « @0,25 » dans Templates.CITIES) : devant sa façade (au nord),
# la place du marché, sur l'axe de la porte du nord. Ses échoppes sont posées par le mod (TownStalls)
CATH_DZ = 25
MARKET_HW, MARKET_L = 26, 47    # demi-largeur (x) et longueur (z) de la place
STALL_X, STALL_Z = 14, (-16, -5, 6, 17)  # façades des échoppes, comptées du milieu de la place (voir TownStalls.MARKET)
AVENUE = 2      # demi-largeur des avenues (5 blocs)
GAP = 3         # rue minimale entre deux pâtés

GRASS, DIRT, GRAVEL, COBBLE, STONEBRICK = 2, 3, 13, 4, 98
# portes (x0, z0, x1, z1 inclus) et tours d'angle
FEATURES = [(59, 1, 73, 9), (59, 123, 73, 131), (1, 59, 9, 73), (123, 59, 131, 73),
            (21, 21, 24, 24), (108, 21, 111, 24), (21, 108, 24, 111), (108, 108, 111, 111)]
# pas de la structure : plantes, feuilles, clôtures, torches… (pour trouver les maisons)
LIGHT = {0, 31, 37, 38, 175, 106, 18, 161, 85, 113, 188, 189, 190, 191, 192, 139, 59, 141, 142, 50, 76, 65, 171}

# ce qui pousse : ne compte pas comme un morceau de maison
PLANTS = [0, 31, 37, 38, 175, 106, 18, 161, 59, 141, 142]
# blocs de maison (bois, tuiles, laine, verre, bibliothèques…), absents du rempart
HOUSE = [5, 17, 20, 35, 47, 53, 54, 64, 96, 102, 113, 114, 125, 126, 134, 135, 136]


def load(path):
    t = nbtlib.load(path)
    w, h, l = int(t['Width']), int(t['Height']), int(t['Length'])
    blocks = (np.array(t['Blocks'], dtype=np.int16) & 0xff).reshape(h, l, w)
    data = (np.array(t['Data'], dtype=np.int16) & 0xf).reshape(h, l, w)
    return t, blocks, data


def main():
    t, b, d = load(SRC)
    H, L, W = b.shape
    zz, xx = np.mgrid[0:L, 0:W]
    r = np.hypot(xx - C, zz - C)
    ground = b[G]

    # hauteur de la structure au-dessus du sol, par colonne
    solid = np.isin(b, list(LIGHT), invert=True)
    solid[:G + 1] = False
    top = np.where(solid.any(axis=0), H - 1 - np.argmax(solid[::-1], axis=0) - G, 0)

    feat = np.zeros((L, W), bool)
    for x0, z0, x1, z1 in FEATURES:
        feat[z0:z1 + 1, x0:x1 + 1] = True

    # ---- les pâtés de maisons : maisons reliées entre elles, plus leur cour
    inside = (r < WALL_IN) & ~feat
    core = inside & (top >= 3) & (ground != GRAVEL)
    lab, n = ndimage.label(core)
    sizes = ndimage.sum(core, lab, range(1, n + 1))
    keep = [i + 1 for i in range(n) if sizes[i] >= 12]
    lab = np.where(np.isin(lab, keep), lab, 0)
    dist, (iz, ix) = ndimage.distance_transform_edt(lab == 0, return_indices=True)
    yard = inside & (lab == 0) & (ground != GRAVEL) & (dist <= 3)
    lab = np.where(yard, lab[iz, ix], lab)

    units = []
    for i in keep:
        m = lab == i
        zs, xs = np.nonzero(m)
        cx, cz = xs.mean() - C, zs.mean() - C
        units.append({'id': i, 'xs': xs - C, 'zs': zs - C, 'r': math.hypot(cx, cz), 'c': (cx, cz)})
    units.sort(key=lambda u: u['r'])

    # ---- placement : chaque pâté vise la place qu'il aurait si la ville s'était gonflée autour du parvis
    # (même surface entre lui et le centre, plus le parvis), puis prend la place libre la plus proche
    S = 220  # demi-taille de la grille de travail
    occ = np.zeros((2 * S + 1, 2 * S + 1), bool)
    hx, hz = CATH_W // 2 + PLAZA, CATH_L // 2 + PLAZA
    occ[S + CATH_DZ - hz:S + CATH_DZ + hz + 1, S - hx:S + hx + 1] = True
    mz1 = CATH_DZ - hz - 1             # la place du marché : de mz0 à mz1, comptés du centre de la ville
    mz0 = mz1 - MARKET_L + 1
    occ[S + mz0:S + mz1 + 1, S - MARKET_HW:S + MARKET_HW + 1] = True
    # avenues des portes jusqu'au parvis
    occ[:, S - AVENUE:S + AVENUE + 1] = True
    occ[S - AVENUE:S + AVENUE + 1, :] = True
    # terrains gardés libres de maisons : la caserne (est), les deux guildes (ouest), avec une ruelle autour
    for x0, z0, w, l in ((87, 5, 19, 20), (-107, -25, 20, 22), (-107, 4, 20, 22)):
        occ[S + z0 - 3:S + z0 + l + 3, S + x0 - 3:S + x0 + w + 3] = True
    base_occ = occ.copy()
    taken = np.zeros_like(occ)
    from scipy.signal import fftconvolve
    from scipy.spatial import ConvexHull
    gz, gx = np.mgrid[0:2 * S + 1, 0:2 * S + 1]
    # du plus grand au plus petit : chacun à l'endroit libre où il s'éloigne le moins du centre
    for u in sorted(units, key=lambda u: -len(u['xs'])):
        mx, mz = u['xs'].min(), u['zs'].min()
        F = np.zeros((u['zs'].max() - mz + 1, u['xs'].max() - mx + 1))
        F[u['zs'] - mz, u['xs'] - mx] = 1
        blocked = (base_occ | ndimage.binary_dilation(taken, iterations=GAP)).astype(float)
        hits = fftconvolve(blocked, F[::-1, ::-1], mode='valid') > 0.5
        pts = np.stack([u['xs'] - mx, u['zs'] - mz], 1)
        try:
            hull = pts[ConvexHull(pts).vertices]
        except Exception:
            hull = pts
        h0, w0 = hits.shape
        Z0, X0 = gz[:h0, :w0], gx[:h0, :w0]
        far = np.zeros(hits.shape)
        for px, pz in hull:
            far = np.maximum(far, np.hypot(X0 + px - S, Z0 + pz - S))
        far[hits] = 1e9
        k = np.unravel_index(np.argmin(far), far.shape)
        dz, dx = k[0] - S - mz, k[1] - S - mx
        u['dx'], u['dz'] = int(dx), int(dz)
        taken[u['zs'] + dz + S, u['xs'] + dx + S] = True

    # tassement : chaque pâté glisse vers le centre tant qu'il y a la place (les rues restent larges de GAP)
    def footprint(u, dx, dz):
        return u['zs'] + dz + S, u['xs'] + dx + S

    moved = True
    rounds = 0
    while moved and rounds < 200:
        moved = False
        rounds += 1
        for u in sorted(units, key=lambda u: math.hypot(u['c'][0] + u['dx'], u['c'][1] + u['dz'])):
            Z, X = footprint(u, u['dx'], u['dz'])
            taken[Z, X] = False
            others = ndimage.binary_dilation(taken, iterations=GAP)
            block = others | base_occ
            cx, cz = u['c'][0] + u['dx'], u['c'][1] + u['dz']
            nrm = math.hypot(cx, cz) or 1
            ix, iz = -cx / nrm, -cz / nrm
            best = None
            cands = []
            for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)):
                dx, dz = u['dx'] + sx, u['dz'] + sz
                nr = math.hypot(u['c'][0] + dx, u['c'][1] + dz)
                if nr < nrm - 0.3:
                    cands.append((nr, dx, dz))
            for nr, dx, dz in sorted(cands):
                Z2, X2 = footprint(u, dx, dz)
                if not block[Z2, X2].any():
                    best = (dx, dz)
                    break
            if best:
                u['dx'], u['dz'] = best
                moved = True
            Z, X = footprint(u, u['dx'], u['dz'])
            taken[Z, X] = True
    print('tassement :', rounds, 'tours')
    for u in units:
        rs=[math.hypot(x + u['dx'], z + u['dz']) for x, z in zip(u['xs'], u['zs'])]
    reach = max(math.hypot(x + u['dx'], z + u['dz']) for u in units for x, z in zip(u['xs'], u['zs']))

    # ---- nouvelle enceinte : les portes débordent de 2,5 blocs vers l'intérieur ; rue de ronde de 4 blocs
    # (jamais moins de 56 : les potagers, la caserne et les guildes ont besoin de place ; les gardes comptent sur ce rayon)
    delta = max(56, math.ceil(reach + 5 - 57))
    R = math.ceil(65 + delta + 3)       # demi-taille de la nouvelle ville
    NW = 2 * R + 1
    NC = R
    print(f'pâtés : {len(units)}, plus loin : {reach:.1f}, mur élargi de {delta} blocs, ville {NW}×{NW}')

    nb = np.zeros((H, NW, NW), np.int16)
    nd = np.zeros((H, NW, NW), np.int16)
    nb[:G] = DIRT
    nb[G] = GRASS
    owner = np.zeros((NW, NW), np.int32)   # 0 libre, >0 pâté, -1 mur
    moves = {}                               # (x, z) d'origine -> (x, z) nouveau, pour les coffres, lits…

    def put(sx, sz, tx, tz):
        nb[:, tz, tx] = b[:, sz, sx]
        nd[:, tz, tx] = d[:, sz, sx]

    for u in units:
        for x, z in zip(u['xs'], u['zs']):
            sx, sz = x + C, z + C
            tx, tz = sx + u['dx'] + NC - C, sz + u['dz'] + NC - C
            put(sx, sz, tx, tz)
            owner[tz, tx] = u['id']
            moves[(sx, sz)] = (tx, tz)

    # portes et tours : déplacées d'un bloc entier vers l'extérieur, sans déformation
    fboxes = []
    for x0, z0, x1, z1 in FEATURES:
        fx, fz = (x0 + x1) / 2 - C, (z0 + z1) / 2 - C
        nrm = math.hypot(fx, fz)
        dx, dz = int(round(fx / nrm * delta)), int(round(fz / nrm * delta))
        for sz in range(z0, z1 + 1):
            for sx in range(x0, x1 + 1):
                tx, tz = sx + dx + NC - C, sz + dz + NC - C
                put(sx, sz, tx, tz)
                owner[tz, tx] = -1
                moves[(sx, sz)] = (tx, tz)
        fboxes.append((x0 + dx + NC - C, z0 + dz + NC - C, x1 + dx + NC - C, z1 + dz + NC - C))

    # le mur entre elles : chaque colonne prend la coupe du mur d'origine au même angle (ou au plus proche
    # angle où le mur est libre de porte, de tour et de maison accolée)
    # (ni bois, ni tuiles, ni feuilles, ni cultures : sinon des bouts de maisons se retrouvent dans le rempart)
    foreign = np.isin(b, HOUSE + [18, 161, 59, 60, 86, 91, 141, 142, 170])
    foreign[:G] = False
    clean = (r >= WALL_IN) & (r <= WALL_OUT + 0.5) & ~feat & (top <= 7) & ~foreign.any(axis=0)
    for tz in range(NW):
        for tx in range(NW):
            if owner[tz, tx] == -1:
                continue
            rho = math.hypot(tx - NC, tz - NC)
            rs = rho - delta
            if rs < WALL_IN or rs > WALL_OUT:
                continue
            phi = math.atan2(tz - NC, tx - NC)
            for k in range(0, 400):
                a = phi + (k // 2) * 0.004 * (1 if k % 2 == 0 else -1)
                sx, sz = int(round(C + rs * math.cos(a))), int(round(C + rs * math.sin(a)))
                if 0 <= sx < W and 0 <= sz < L and clean[sz, sx]:
                    put(sx, sz, tx, tz)
                    owner[tz, tx] = -1
                    break

    # ---- rues et parvis
    zz2, xx2 = np.mgrid[0:NW, 0:NW]
    rho = np.hypot(xx2 - NC, zz2 - NC)
    within = rho < WALL_IN + delta
    free = within & (owner == 0)
    near = ndimage.binary_dilation(owner > 0, iterations=2)
    avenue = (np.abs(xx2 - NC) <= AVENUE) | (np.abs(zz2 - NC) <= AVENUE)
    ronde = rho >= WALL_IN + delta - 5
    plaza = (np.abs(xx2 - NC) <= hx) & (np.abs(zz2 - NC - CATH_DZ) <= hz)
    market = (np.abs(xx2 - NC) <= MARKET_HW) & (zz2 >= NC + mz0) & (zz2 <= NC + mz1)
    plaza |= market
    rng = np.random.default_rng(7)
    street = free & (near | avenue | ronde) & ~plaza
    nb[G][street] = GRAVEL
    nb[G + 1:][:, street] = 0
    # parvis en pierre taillée (un peu de moussue et de fissurée)
    pz = free & plaza
    nb[G][pz] = STONEBRICK
    nd[G][pz] = rng.choice([0, 0, 0, 0, 0, 0, 0, 0, 1, 2], size=pz.sum())
    nb[G + 1:][:, pz] = 0
    # sous les rues et le parvis : de la terre (les anciens souterrains ne mènent plus nulle part)
    under = free
    nb[:G][:, under] = DIRT
    nd[:G][:, under] = 0

    market_square(nb, nd, NC, NC + mz0 + MARKET_L // 2)
    print(f'place du marché : milieu {NC}, {NC + mz0 + MARKET_L // 2}')

    # ---- les morceaux de maisons au-dessus des rues (avancées de toit, étages en encorbellement, murs bâtis sur le
    # gravier) : le découpage en pâtés s'arrête au bord des rues et les laissait derrière, d'où des maisons coupées.
    # Chaque colonne oubliée suit le pâté auquel elle est accrochée.
    solid_above = ~np.isin(b, PLANTS)
    solid_above[:G + 1] = False
    leaning = np.isin(b, HOUSE)  # maisons adossées au rempart : on n'emporte que leurs blocs, pas ceux du mur
    leaning[:G + 1] = False
    against = (r >= WALL_IN) & (r <= WALL_OUT + 1) & ~feat & leaning.any(axis=0)
    lost = (inside & (lab == 0) & solid_above.any(axis=0)) | against
    # le bon pâté est celui dont les blocs touchent la colonne à la même hauteur (une avancée de toit peut frôler
    # la maison d'en face) ; de proche en proche, le contact le plus large d'abord
    grown = lab.copy()
    todo = {(int(z), int(x)) for z, x in zip(*np.nonzero(lost))}
    while todo:
        best = {}
        for z, x in todo:
            score = {}
            for dz, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)):
                o = grown[z + dz, x + dx]
                if o == 0:
                    continue
                here, there = solid_above[:, z, x], solid_above[:, z + dz, x + dx]
                near_y = there.copy()
                near_y[1:] |= there[:-1]
                near_y[:-1] |= there[1:]
                # même hauteur : plein contact ; un cran d'écart (pente de toit) : contact faible
                touch = 4 * int((here & there).sum()) + int((here & near_y).sum())
                if touch:
                    score[int(o)] = score.get(int(o), 0) + touch
            if score:
                o = max(score, key=score.get)
                best[(z, x)] = (score[o], o)
        if not best:
            break
        top_score = max(v for v, _ in best.values())
        for c, (v, o) in best.items():
            if v * 2 >= top_score:
                grown[c] = o
                todo.discard(c)
    shift = {u['id']: (u['dx'] + NC - C, u['dz'] + NC - C) for u in units}
    mended = np.zeros((NW, NW), bool)
    for sz, sx in zip(*np.nonzero(lost & (grown > 0))):
        ddx, ddz = shift[grown[sz, sx]]
        tx, tz = sx + ddx, sz + ddz
        if owner[tz, tx] != 0 or plaza[tz, tx] or not within[tz, tx]:
            continue
        low = G + 1 + int(np.argmax(solid_above[G + 1:, sz, sx]))
        if avenue[tz, tx] and low < G + 4:
            continue  # on n'obstrue pas une avenue
        if against[sz, sx]:
            col = leaning[:, sz, sx]
            nb[col, tz, tx], nd[col, tz, tx] = b[col, sz, sx], d[col, sz, sx]
            owner[tz, tx] = grown[sz, sx]
            mended[tz, tx] = True
            continue
        if ground[sz, sx] not in (GRASS, DIRT, GRAVEL):
            nb[G, tz, tx], nd[G, tz, tx] = b[G, sz, sx], d[G, sz, sx]
        nb[G + 1:, tz, tx], nd[G + 1:, tz, tx] = b[G + 1:, sz, sx], d[G + 1:, sz, sx]
        owner[tz, tx] = grown[sz, sx]
        moves[(sx, sz)] = (tx, tz)
        mended[tz, tx] = True
    print(f'maisons complétées : {mended.sum()} colonnes sur {lost.sum()} oubliées')

    # ---- l'herbe qui reste : potagers clos, vergers, lampadaires le long des avenues
    grass = free & ~street & ~plaza & ~mended
    used = np.zeros_like(grass)

    # terrain de la caserne (posée par le mod) : au sud de l'avenue de l'est, sa cour donnant sur l'avenue
    BW, BL = 19, 20
    best = None
    tx, tz = NC + 75, NC + AVENUE + 3
    for z0 in range(NC + AVENUE + 1, NW - BL):
        for x0 in range(NC, NW - BW):
            if grass[z0:z0 + BL, x0:x0 + BW].all():
                dd = math.hypot(x0 + BW / 2 - tx, z0 - tz)
                if best is None or dd < best[0]:
                    best = (dd, x0, z0)
    if best is None:
        raise SystemExit('pas de place pour la caserne')
    _, bx, bz = best
    used[bz - 1:bz + BL + 1, bx - 1:bx + BW + 1] = True
    # chemin de la cour à l'avenue
    for z in range(NC + AVENUE + 1, bz):
        for x in range(bx + BW // 2 - 1, bx + BW // 2 + 2):
            if owner[z, x] == 0:
                nb[G, z, x], nd[G, z, x] = GRAVEL, 0
                nb[G + 1:G + 6, z, x] = 0
                used[z, x] = True
    print(f'caserne : coin {bx}, {bz} (par rapport au centre {bx - NC}, {bz - NC}), {BW}×{BL}')

    # terrains des deux guildes (posées par le mod, GuildHalls) : face à face de part et d'autre de l'avenue de
    # l'ouest, juste après la porte
    GW, GL = 20, 22
    # la ruelle qui longe les maisons voisines peut être rétrécie d'un bloc, pas plus
    clear = free & ~avenue & ~ronde & ~plaza & ~ndimage.binary_dilation(owner != 0, iterations=1)
    for name, z_near, side in (('aventuriers', NC - AVENUE - 2, -1), ('marchands', NC + AVENUE + 2, 1)):
        best = None
        for off in range(0, 12):
            z0 = z_near + off * side - (GL - 1 if side < 0 else 0)
            for x0 in range(5, NC - hx - GW):
                if clear[z0:z0 + GL, x0:x0 + GW].all() and (best is None or (off, x0) < best):
                    best = (off, x0, z0)
        if best is None:
            raise SystemExit(f'pas de place pour la guilde des {name}')
        off, gx0, gz0 = best
        used[gz0 - 2:gz0 + GL + 2, gx0 - 2:gx0 + GW + 2] = True
        # parvis de gravier entre la façade et l'avenue
        for k in range(0, off + 2):
            z = z_near + (k - 2 + 1) * side
            for x in range(gx0 + 4, gx0 + GW - 4):
                if owner[z, x] == 0:
                    nb[G, z, x], nd[G, z, x] = GRAVEL, 0
                    nb[G + 1:G + 6, z, x] = 0
        print(f'guilde des {name} : coin {gx0}, {gz0}, {GW}×{GL}')

    # terrain de la banque (posée par le mod, BankHall) : à l'ouest de l'avenue du nord, façade sur l'avenue, au plus
    # près de la place du marché ; profondeur le long de x, largeur le long de z
    KD, KW = 14, 12
    spots = [(-z0, off) for off in range(0, 6) for z0 in range(12, NC + mz0 - KW - 1)
             if clear[z0:z0 + KW, NC - AVENUE - 2 - off - KD + 1:NC - AVENUE - 1 - off].all()]
    if not spots:
        raise SystemExit('pas de place pour la banque')
    kz0, off = min(spots)
    kz0, kx0 = -kz0, NC - AVENUE - 2 - off - KD + 1
    used[kz0 - 2:kz0 + KW + 2, kx0 - 2:kx0 + KD + 2] = True
    for z in range(kz0 + 3, kz0 + KW - 3):
        for x in range(kx0 + KD, NC - AVENUE):
            nb[G, z, x], nd[G, z, x] = GRAVEL, 0
            nb[G + 1:G + 6, z, x] = 0
    print(f'banque : coin {kx0}, {kz0}, {KD}×{KW}')

    def room(x0, z0, w, l, margin=1):
        if x0 - margin < 0 or z0 - margin < 0 or x0 + w + margin > NW or z0 + l + margin > NW:
            return False
        return grass[z0 - margin:z0 + l + margin, x0 - margin:x0 + w + margin].all() and \
            not used[z0 - margin:z0 + l + margin, x0 - margin:x0 + w + margin].any()

    crops = [(59, 7), (141, 7), (142, 7)]  # blé, carottes, pommes de terre (mûrs)
    plots = 0
    cells = list(zip(*np.nonzero(grass)))
    rng.shuffle(cells)
    for z0, x0 in cells:
        w, l = (9, 7) if rng.random() < 0.5 else (7, 9)
        if not room(x0, z0, w, l):
            continue
        used[z0 - 1:z0 + l + 1, x0 - 1:x0 + w + 1] = True
        plots += 1
        kind = crops[rng.integers(len(crops))]
        for z in range(z0, z0 + l):
            for x in range(x0, x0 + w):
                edge = x in (x0, x0 + w - 1) or z in (z0, z0 + l - 1)
                if edge:
                    nb[G + 1, z, x] = 85  # clôture
                    continue
                mid = (z == z0 + l // 2) if w > l else (x == x0 + w // 2)
                if mid:
                    nb[G, z, x] = 9  # rigole d'eau
                    continue
                nb[G, z, x], nd[G, z, x] = 60, 7  # terre labourée humide
                nb[G + 1, z, x], nd[G + 1, z, x] = kind
        # portillon du côté du centre
        cx, cz = x0 + w // 2, z0 + l // 2
        if abs(cx - NC) > abs(cz - NC):
            gx_, gz_ = (x0 if cx > NC else x0 + w - 1), cz
        else:
            gx_, gz_ = cx, (z0 if cz > NC else z0 + l - 1)
        nb[G + 1, gz_, gx_], nd[G + 1, gz_, gx_] = 107, (1 if abs(cx - NC) > abs(cz - NC) else 0)
        if nb[G, gz_, gx_] in (9, 60):
            nb[G, gz_, gx_], nd[G, gz_, gx_] = GRASS, 0
    trees = 0
    for z0, x0 in cells:
        if not room(x0 - 2, z0 - 2, 5, 5, margin=0) or rng.random() < 0.55:
            continue
        used[z0 - 3:z0 + 4, x0 - 3:x0 + 4] = True
        trees += 1
        hgt = int(rng.integers(4, 6))
        leaf = (18, 4) if rng.random() < 0.75 else (18, 6)  # chêne ou bouleau, feuilles qui ne tombent pas
        log = (17, 0) if leaf[1] == 4 else (17, 2)
        for y in range(G + hgt - 2, G + hgt + 2):
            rad = 2 if y < G + hgt else 1
            for dz in range(-rad, rad + 1):
                for dx in range(-rad, rad + 1):
                    if abs(dx) == rad and abs(dz) == rad and (y >= G + hgt or rng.random() < 0.5):
                        continue
                    nb[y, z0 + dz, x0 + dx], nd[y, z0 + dz, x0 + dx] = leaf
        for y in range(G + 1, G + hgt + 1):
            nb[y, z0, x0], nd[y, z0, x0] = log
    lamps = 0
    for k in range(8, int(WALL_IN + delta) - 8, 9):
        for sgn in (-1, 1):
            for side in (-1, 1):
                for x, z in ((NC + side * (AVENUE + 1), NC + sgn * k), (NC + sgn * k, NC + side * (AVENUE + 1))):
                    if 0 <= x < NW and 0 <= z < NW and street[z, x] and owner[z, x] == 0:
                        nb[G + 1:G + 4, z, x] = 85
                        nb[G + 4, z, x], nd[G + 4, z, x] = 50, 5  # torche sur le poteau
                        lamps += 1
    print(f'potagers : {plots}, arbres : {trees}, lampadaires : {lamps}')

    # ---- blocs spéciaux (coffres, lits, panneaux…) : suivent leur colonne
    tes = []
    for te in t['TileEntities']:
        key = (int(te['x']), int(te['z']))
        if key in moves:
            te = te.copy()
            te['x'] = nbtlib.Int(moves[key][0])
            te['z'] = nbtlib.Int(moves[key][1])
            tes.append(te)

    # l'eau dont le bord n'a pas suivi (abreuvoir, bassin) se répandrait dans la rue : on la retire
    while True:
        water = np.isin(nb, (8, 9))
        water[:G + 1] = False
        empty = nb == 0
        spill = np.zeros_like(water)
        for axis in (1, 2):
            for step in (-1, 1):
                spill |= water & np.roll(empty, step, axis=axis)
        spill |= water & np.roll(empty, 1, axis=0)
        if not spill.any():
            break
        nb[spill], nd[spill] = 0, 0

    out = nbtlib.File({
        'Width': nbtlib.Short(NW), 'Height': nbtlib.Short(H), 'Length': nbtlib.Short(NW),
        'Materials': nbtlib.String('Alpha'),
        'Blocks': nbtlib.ByteArray(nb.astype(np.int8).flatten()),
        'Data': nbtlib.ByteArray(nd.astype(np.int8).flatten()),
        'TileEntities': nbtlib.List[nbtlib.Compound](tes),
        'Entities': nbtlib.List[nbtlib.Compound]([]),
    }, gzipped=True, root_name='Schematic')
    out.save(DST)
    print('écrit', DST, f'({len(tes)} blocs spéciaux)')

    if len(sys.argv) > 1:
        preview(nb, sys.argv[1])


def market_square(nb, nd, cx, cz):
    """La place du marché : dallage, fontaine au milieu, arbres, bancs et lanternes ; la place des échoppes reste vide."""
    def put(x, y, z, block, data=0):
        nb[G + y, cz + z, cx + x], nd[G + y, cz + z, cx + x] = block, data

    hw, hl = MARKET_HW, MARKET_L // 2
    andesite, bricks = (1, 6), (98, 0)
    for z in range(-hl, hl + 1):
        for x in range(-hw, hw + 1):
            border = abs(x) == hw or abs(z) == hl
            # l'allée centrale, l'allée des clients devant chaque rang d'échoppes, et un anneau autour de la fontaine
            lane = abs(x) == AVENUE + 1 or abs(x) == STALL_X - 4
            ring = 6.5 <= math.hypot(x, z) < 7.5
            inner = math.hypot(x, z) < 6.5
            if border or ring or (lane and not inner):
                put(x, 0, z, *andesite)
    # la fontaine : bassin rond, colonne au milieu
    for z in range(-4, 5):
        for x in range(-4, 5):
            q = math.hypot(x, z)
            if q < 3.4:
                put(x, 0, z, *bricks)
                put(x, 1, z, 9)
            elif q < 4.5:
                put(x, 1, z, *bricks)
    put(0, 1, 0, *bricks)
    put(0, 2, 0, *bricks)
    put(0, 3, 0, 98, 3)
    for x, z in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        put(x, 1, z, *bricks)
        put(x, 2, z, 44, 5)
    put(0, 4, 0, 139)
    put(0, 5, 0, 169)
    # bancs autour de la fontaine (escaliers : le dossier à l'opposé de l'eau)
    for sx in (-1, 1):
        for sz in (-1, 1):
            for k in (5, 6, 7):
                put(sx * k, 1, sz * 9, 53, 2 if sz > 0 else 3)
    # des arbres en bac derrière les échoppes, et des lanternes entre elles
    for sx in (-1, 1):
        for tz in (-17, 0, 17):
            x0 = sx * 22
            for z in range(-1, 2):
                for x in range(-1, 2):
                    put(x0 + x, 1, tz + z, *(GRASS, 0) if x == z == 0 else bricks)
            for y in range(5, 9):
                rad = 2 if y < 7 else 1
                for z in range(-rad, rad + 1):
                    for x in range(-rad, rad + 1):
                        if abs(x) == rad and abs(z) == rad:
                            continue
                        put(x0 + x, y, tz + z, 18, 4)
            for y in range(2, 8):
                put(x0, y, tz, 17)
        for a, b in zip(STALL_Z, STALL_Z[1:]):
            x, z = sx * (STALL_X + 1), (a + b) // 2
            for y in (1, 2, 3):
                put(x, y, z, 85)
            put(x, 4, z, 50, 5)


def preview(nb, path):
    from PIL import Image
    H, L, W = nb.shape
    col = {1: (125, 125, 125), 2: (90, 150, 60), 3: (130, 90, 60), 4: (110, 110, 110), 5: (180, 140, 90),
           13: (175, 165, 155), 17: (100, 75, 40), 18: (40, 110, 30), 98: (150, 150, 150), 35: (230, 230, 230),
           43: (170, 170, 170), 44: (190, 190, 190), 53: (170, 130, 80), 67: (115, 115, 115), 85: (140, 100, 60),
           126: (180, 140, 90), 125: (180, 140, 90), 9: (50, 80, 220), 8: (50, 80, 220), 114: (90, 35, 35),
           112: (90, 35, 35), 136: (150, 110, 70), 135: (200, 180, 120), 134: (110, 80, 50)}
    skip = {0, 31, 37, 38, 175, 106, 50}
    img = np.zeros((L, W, 3), np.uint8)
    for z in range(L):
        for x in range(W):
            for y in range(H - 1, -1, -1):
                v = int(nb[y, z, x])
                if v not in skip:
                    c = np.array(col.get(v, (200, 60, 200)), float)
                    f = 0.6 + 0.4 * min(1, (y - G) / 20) if y >= G else 0.5
                    img[z, x] = np.clip(c * f, 0, 255)
                    break
    Image.fromarray(img).resize((W * 3, L * 3), Image.NEAREST).save(path)


if __name__ == '__main__':
    main()
