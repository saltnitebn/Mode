#!/usr/bin/env python3
"""
Construit pour le mod avec l'outil de construction de Nathan (mcbuild), sans rien écrire bloc par bloc.

    python3 tools/batir.py "une guilde médiévale grand" --apercu     # une phrase (générateur de l'outil)
    python3 tools/batir.py tools/plans/etal.yaml --apercu            # un plan (format : docs/FORMAT.md de l'outil)
    python3 tools/batir.py "une guilde nordique" --nom auberge --installer   # range le .schem dans le mod

L'outil n'est jamais modifié : https://github.com/saltnitebn/outil-de-construction- (cloné à côté du mod, ou
MCBUILD=<dossier>, ou la copie de /mnt/project-files/outil-construction/). Il faut pyyaml et pillow.

Ce que ce script ajoute pour le mod :
- les blocs du mod dans les plans : « colonie:trade_counter[facing=north] » (lus dans assets/colonie/blockstates) ;
- au sol (y=0), les cases vides du plan laissent le terrain en place au lieu d'y creuser un trou ;
- une phrase que l'outil ne comprend pas est refusée (sinon il bâtit une maison sans prévenir) ;
- des contrôles : on peut entrer, et chaque balance est sur une échoppe conforme (même règle que Shops.check).
"""
import argparse
import json
import os
import re
import sys

ICI = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.dirname(ICI)
RES = os.path.join(MOD, 'src/main/resources')
OUTILS = [os.environ.get('MCBUILD'), os.path.join(MOD, '..', 'outil-de-construction-'),
          '/mnt/project-files/outil-construction']
PREFIXE = 'colonie_'     # l'outil ne connaît que « minecraft: » : nom provisoire, corrigé dans le .schem


def charger_outil():
    for d in filter(None, OUTILS):
        if os.path.isdir(os.path.join(d, 'mcbuild')):
            sys.dont_write_bytecode = True   # rien d'écrit dans le dépôt de l'outil
            sys.path.insert(0, os.path.abspath(d))
            return os.path.abspath(d)
    sys.exit("Outil introuvable : clone outil-de-construction- à côté du mod, ou MCBUILD=<dossier>.")


def ajouter_blocs_du_mod(B):
    """Déclare les blocs du mod à l'outil ; leurs propriétés viennent de leurs fichiers blockstates."""
    dossier = os.path.join(RES, 'assets/colonie/blockstates')
    for f in sorted(os.listdir(dossier)):
        with open(os.path.join(dossier, f), encoding='utf-8') as h:
            variantes = json.load(h).get('variants', {})
        valeurs = {}
        for cle in variantes:
            for kv in filter(None, cle.split(',')):
                k, v = kv.split('=')
                if v not in valeurs.setdefault(k, []):
                    valeurs[k].append(v)
        B.registry()[PREFIXE + f[:-5]] = [{k: v[0] for k, v in valeurs.items()}, valeurs, 0]
    lire = B.parse
    B.parse = lambda texte: lire(re.sub(r'^\s*colonie:', PREFIXE, texte))


def echoppes(v):
    """Défauts des échoppes, d'après Shops.check. Renvoie (nombre de balances, défauts)."""
    cote = {'north': (0, -1), 'east': (1, 0), 'south': (0, 1), 'west': (-1, 0)}
    droite = {'north': 'east', 'east': 'south', 'south': 'west', 'west': 'north'}
    nom = lambda x, y, z: getattr(v.get(x, y, z), 'name', 'air')
    libre = lambda x, y, z: nom(x, y, z) == 'air' or 'carpet' in nom(x, y, z)
    n, defauts = 0, []
    for (x, y, z), b in v.cells.items():
        if b.name != PREFIXE + 'trade_counter':
            continue
        n += 1
        manques = ['aucun coffre ni table de métier à côté']
        for dx, dz in cote.values():
            cx, cy, cz = x + dx, y - 1, z + dz
            c = v.get(cx, cy, cz)
            if c is None or not (c.name == 'chest' or c.name.startswith(PREFIXE + 'hut_')):
                continue
            fx, fz = cote[c.props['facing']]
            sx, sz = cote[droite[c.props['facing']]]
            if (dx, dz) not in ((sx, sz), (-sx, -sz)):
                continue
            manques = []
            if c.props.get('type', 'single') != 'single':
                manques.append('coffre double')
            if any(nom(cx + s * sx, cy, cz + s * sz) != 'barrel' for s in (-1, 1)):
                manques.append('tonneaux')
            if not any(all(nom(cx + fx + i * sx, cy + h, cz + fz + i * sz) == ('white_wool' if i % 2 else 'red_wool')
                           for i in range(-2, 3)) for h in (2, 3, 4)):
                manques.append('auvent rouge et blanc de 5')
            if not all(libre(cx + s * fx, cy + h, cz + s * fz) for s in (-1, 1) for h in (0, 1)):
                manques.append('place devant ou derrière')
            break
        if manques:
            defauts.append(f"échoppe en {x},{y},{z} : {', '.join(manques)}")
    return n, defauts


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('quoi', help='une phrase, ou un plan .yaml')
    ap.add_argument('--nom')
    ap.add_argument('--face', default='sud', choices=['sud', 'ouest', 'nord', 'est'], help='côté de la façade')
    ap.add_argument('--sortie', default=os.path.join(MOD, 'build', 'batir'))
    ap.add_argument('--apercu', action='store_true')
    ap.add_argument('--installer', action='store_true', help='ranger le .schem dans data/colonie/schematics/')
    a = ap.parse_args()

    outil = charger_outil()
    from mcbuild import blocks as B, demande, export, marche, plan, references, render
    ajouter_blocs_du_mod(B)
    if a.quoi.endswith(('.yaml', '.yml')):
        v = plan.load(a.quoi)
    else:
        mots = re.findall(r'[a-z]+', demande._norm(a.quoi))
        if not references.cherche_nom(a.quoi) and not any(
                m in demande.TYPE_MOTS or m.rstrip('sx') in demande.TYPE_MOTS for m in mots):
            sys.exit(f"L'outil ne sait pas bâtir « {a.quoi} ». Il connaît : "
                     f"{', '.join(sorted(set(demande.TYPE_MOTS.values()) - {'pays', 'empire', 'continent'}))}. "
                     "Sinon, écris un plan .yaml.")
        v, prog = demande.generer(a.quoi)
        print(f"compris : {prog['type']}, style {prog['style']}, taille {prog['taille']}"
              + (f", inspiré de {prog['inspire']}" if prog.get('inspire') else ''))
    meta = v.meta
    v = v.rotated(plan._ROT[a.face]).connect_all()
    v.meta = meta
    nom = v.meta['nom'] = a.nom or meta['nom']

    defauts = []
    try:
        dedans = len(marche.accessible(v))
    except StopIteration:
        dedans = 0
    if dedans < 0.15 * v.size[0] * v.size[2]:   # maisons, guildes, tours, églises : 35 % et plus
        defauts.append(f"l'entrée semble bouchée : {dedans} cases seulement où marcher depuis la façade")
    nb, d = echoppes(v)
    defauts += d

    w, h, l = v.size
    vide = B.parse('structure_void')
    for x in range(w):
        for z in range(l):
            if v.get(x, 0, z) is None:
                v.cells[(x, 0, z)] = vide

    sortie = os.path.join(RES, 'data/colonie/schematics') if a.installer else a.sortie
    os.makedirs(sortie, exist_ok=True)
    fichier = os.path.join(sortie, nom + '.schem')
    plein = B.Block.full
    B.Block.full = lambda b: plein(b).replace('minecraft:' + PREFIXE, 'colonie:')
    try:
        export.schem(v, fichier)
    finally:
        B.Block.full = plein
    print(f"{fichier} : {w}×{h}×{l}, {sum(v.counts().values()) - v.counts().get('structure_void', 0)} blocs, "
          f"{dedans} cases où marcher" + (f", {nb} échoppe(s)" if nb else ''))
    if a.apercu:
        for c in [c for c, b in v.cells.items() if b == vide]:
            del v.cells[c]
        os.makedirs(a.sortie, exist_ok=True)
        render.render(v, os.path.join(a.sortie, nom + '_vue.png'))
        render.render(v, os.path.join(a.sortie, nom + '_coupe.png'), cut_y=3)
        print(f"aperçus dans {a.sortie}")
    for m in defauts:
        print('À CORRIGER :', m)
    return 1 if defauts else 0


if __name__ == '__main__':
    sys.exit(main())
