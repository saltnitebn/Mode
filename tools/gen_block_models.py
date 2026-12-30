#!/usr/bin/env python3
"""
Génère les modèles 3D des blocs du mod (hôtel de ville, huttes, croix du cimetière).

Aucune image n'est créée : chaque bloc est un petit meuble assemblé à partir des textures de Minecraft
(planches, enclume, foin, objets…) et de celles déjà présentes dans le mod (l'emblème du métier).
Le devant de chaque modèle est la face nord ; l'état « facing » du bloc le fait tourner.

    python3 tools/gen_block_models.py
"""
import json
import os

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "colonie", "models", "block")
FACES = ("north", "south", "east", "west", "up", "down")
FULL = [0, 0, 16, 16]


def box(fr, to, tex, faces=FACES, uv=None, rot=None, skip=(), shade=True):
    """Un pavé. tex : une texture pour toutes les faces, ou un dict face -> texture.
    uv : None (calculé par le jeu d'après la position), "full" (toute la texture), ou dict face -> uv."""
    f = {}
    for face in faces:
        if face in skip:
            continue
        t = tex.get(face, tex.get("*")) if isinstance(tex, dict) else tex
        if t is None:
            continue
        d = {"texture": t}
        if uv == "full":
            d["uv"] = FULL
        elif isinstance(uv, dict) and face in uv:
            d["uv"] = uv[face]
        elif any(c < 0 or c > 16 for c in (*fr, *to)):
            d["uv"] = auto_uv(face, fr, to)  # hors du bloc : le calcul du jeu sortirait de la texture
        f[face] = d
    e = {"from": list(fr), "to": list(to), "faces": f}
    if rot:
        e["rotation"] = rot
    if not shade:
        e["shade"] = False
    return e


def auto_uv(face, fr, to):
    """Les uv que le jeu calcule d'après la position, ramenées dans la texture (0..16)."""
    (x0, y0, z0), (x1, y1, z1) = fr, to
    u0, v0, u1, v1 = {
        "down": (x0, 16 - z1, x1, 16 - z0), "up": (x0, z0, x1, z1),
        "north": (16 - x1, 16 - y1, 16 - x0, 16 - y0), "south": (x0, 16 - y1, x1, 16 - y0),
        "west": (z0, 16 - y1, z1, 16 - y0), "east": (16 - z1, 16 - y1, 16 - z0, 16 - y0),
    }[face]

    def fit(a, b):
        if b - a >= 16:
            return 0, 16
        shift = -a if a < 0 else (16 - b if b > 16 else 0)
        return a + shift, b + shift

    u0, u1 = fit(u0, u1)
    v0, v1 = fit(v0, v1)
    return [round(u0, 4), round(v0, 4), round(u1, 4), round(v1, 4)]


def r(origin, axis, angle):
    return {"origin": list(origin), "axis": axis, "angle": angle}


def sprite(fr, to, tex, rot=None):
    """Un objet plat (épée, hache, plume…) : un plan sans épaisseur, vu des deux côtés."""
    (x0, y0, z0), (x1, y1, z1) = fr, to
    if z0 == z1:
        faces = {"north": {"texture": tex, "uv": [16, 0, 0, 16]}, "south": {"texture": tex, "uv": FULL}}
    elif x0 == x1:
        faces = {"west": {"texture": tex, "uv": FULL}, "east": {"texture": tex, "uv": [16, 0, 0, 16]}}
    else:  # posé à plat
        faces = {"up": {"texture": tex, "uv": FULL}, "down": {"texture": tex, "uv": FULL}}
    e = {"from": list(fr), "to": list(to), "faces": faces}
    if rot:
        e["rotation"] = rot
    return e


def cross(cx, y, cz, size, height, tex):
    """Une plante (deux plans croisés), centrée en (cx, cz)."""
    h = size / 2
    o = [cx, y, cz]
    return [
        sprite([cx - h, y, cz], [cx + h, y + height, cz], tex, r(o, "y", 45)),
        sprite([cx - h, y, cz], [cx + h, y + height, cz], tex, r(o, "y", -45)),
    ]


def lantern(x, y, z, tex="#lantern"):
    """La lanterne du jeu, posée en (x, y, z) (centre de sa base)."""
    dx, dz = x - 8, z - 8
    sh = lambda p: [p[0] + dx, p[1] + y, p[2] + dz]
    return [
        {"from": sh([5, 0, 5]), "to": sh([11, 7, 11]), "faces": {
            "down": {"uv": [0, 9, 6, 15], "texture": tex}, "up": {"uv": [0, 9, 6, 15], "texture": tex},
            **{f: {"uv": [0, 2, 6, 9], "texture": tex} for f in ("north", "south", "east", "west")}}},
        {"from": sh([6, 7, 6]), "to": sh([10, 9, 10]), "faces": {
            "up": {"uv": [1, 10, 5, 14], "texture": tex},
            **{f: {"uv": [1, 0, 5, 2], "texture": tex} for f in ("north", "south", "east", "west")}}},
        {"from": sh([6.5, 9, 8]), "to": sh([9.5, 11, 8]), "rotation": r(sh([8, 8, 8]), "y", 45), "shade": False,
         "faces": {"north": {"uv": [14, 1, 11, 3], "texture": tex}, "south": {"uv": [11, 1, 14, 3], "texture": tex}}},
        {"from": sh([8, 9, 6.5]), "to": sh([8, 11, 9.5]), "rotation": r(sh([8, 8, 8]), "y", 45), "shade": False,
         "faces": {"west": {"uv": [14, 10, 11, 12], "texture": tex}, "east": {"uv": [11, 10, 14, 12], "texture": tex}}},
    ]


def small(elements, x, y, z, k):
    """Les mêmes éléments, réduits k fois autour du point (x, y, z)."""
    c = (x, y, z)
    sc = lambda p: [round(o + (v - o) * k, 4) for v, o in zip(p, c)]
    for e in elements:
        e["from"], e["to"] = sc(e["from"]), sc(e["to"])
        if "rotation" in e:
            e["rotation"] = {**e["rotation"], "origin": sc(e["rotation"]["origin"])}
    return elements


def candle(x, y, z):
    """Une bougie allumée (texture du jeu), base en (x, y, z)."""
    t = "#candle"
    return [
        {"from": [x - 1, y, z - 1], "to": [x + 1, y + 4, z + 1], "faces": {
            **{f: {"uv": [0, 8, 2, 12], "texture": t} for f in ("north", "south", "east", "west")},
            "up": {"uv": [0, 6, 2, 8], "texture": t}}},
        {"from": [x - 0.5, y + 4, z], "to": [x + 0.5, y + 5, z], "rotation": r([x, y + 4, z], "y", 45), "shade": False,
         "faces": {"north": {"uv": [0, 5, 1, 6], "texture": t}, "south": {"uv": [0, 5, 1, 6], "texture": t}}},
        {"from": [x - 0.5, y + 4, z], "to": [x + 0.5, y + 5, z], "rotation": r([x, y + 4, z], "y", -45), "shade": False,
         "faces": {"north": {"uv": [0, 5, 1, 6], "texture": t}, "south": {"uv": [0, 5, 1, 6], "texture": t}}},
    ]


def emblem(x0, y0, z, w, h, front, frame="#frame"):
    """La petite enseigne du métier : l'emblème de l'ancienne texture, cloué sur le devant (face nord en z)."""
    return [
        box([x0 - 0.5, y0 - 0.5, z - 0.25], [x0 + w + 0.5, y0 + h + 0.5, z], frame),
        box([x0, y0, z - 0.5], [x0 + w, y0 + h, z - 0.25], {"north": front, "*": frame},
            uv={"north": [4, 1, 12, 7]}),
    ]


def model(textures, elements):
    return {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "textures": textures,
            "elements": elements}


# ---------------------------------------------------------------- hôtel de ville : le bureau du maire

def town_hall():
    t = {"particle": "block/dark_oak_planks", "plank": "block/dark_oak_planks", "log": "block/stripped_dark_oak_log",
         "red": "block/red_wool", "gold": "block/gold_block", "page": "block/white_concrete",
         "cover": "block/brown_terracotta", "ink": "block/black_concrete", "quill": "item/feather",
         "candle": "block/candle_lit", "seal": "block/red_concrete"}
    book = r([7, 13, 6.5], "y", 22.5)
    e = [
        box([0.5, 0, 1.5], [15.5, 1, 15.5], "#log"),  # socle
        box([1, 1, 2], [15, 11, 15], "#plank"),  # caisson
        box([3, 2.5, 1.5], [13, 9.5, 2], "#red"),  # panneau rouge
        box([2.5, 9.5, 1.25], [13.5, 10, 2], "#gold"),
        box([2.5, 2, 1.25], [13.5, 2.5, 2], "#gold"),
        box([2.5, 2.5, 1.25], [3, 9.5, 2], "#gold"),
        box([13, 2.5, 1.25], [13.5, 9.5, 2], "#gold"),
        box([7, 5, 1], [9, 7, 1.5], "#gold"),  # sceau de la ville
        box([0, 11, 1], [16, 12.5, 16], "#log"),  # plateau
        # le registre ouvert
        box([3.5, 12.5, 3.5], [10.5, 12.8, 9.5], "#cover", rot=book),
        box([3.8, 12.8, 3.8], [6.95, 13.4, 9.2], "#page", rot=book),
        box([7.05, 12.8, 3.8], [10.2, 13.4, 9.2], "#page", rot=book),
        box([6.95, 12.8, 3.8], [7.05, 13.1, 9.2], "#cover", rot=book),
        # encrier et plume
        box([11.5, 12.5, 3.5], [13, 14, 5], "#ink"),
        sprite([10.25, 13.25, 4.25], [14.25, 17.25, 4.25], "#quill", r([12.25, 13.25, 4.25], "y", 45)),
        # sceau de cire
        box([4, 12.5, 11], [6, 13.25, 13], "#seal"),
        # plaque aux armes de la ville
        box([1, 12.5, 14], [15, 16, 15.5], "#plank"),
        box([3, 12.75, 13.75], [13, 16, 14], "#red"),
        box([7, 13.5, 13.5], [9, 15.5, 13.75], "#gold"),
    ]
    e += candle(13, 12.5, 11)
    return model(t, e)


# ---------------------------------------------------------------- huttes

def hut_smith():
    """Forge : un petit foyer rougeoyant, son conduit, et l'enclume avec un lingot."""
    t = {"particle": "block/anvil", "body": "block/anvil", "top": "block/anvil_top", "brick": "block/bricks",
         "fire": "block/blast_furnace_front_on", "stone": "block/polished_blackstone_bricks",
         "coal": "block/coal_block", "ingot": "item/iron_ingot", "tongs": "item/iron_sword",
         "front": "colonie:block/hut_smith_front", "frame": "block/dark_oak_planks"}
    e = [
        # foyer
        box([0, 0, 3], [8, 9, 15], {"north": "#fire", "*": "#stone"}, uv={"north": FULL}),
        box([-0.01, 9, 2.5], [8.01, 10, 15.5], "#brick"),
        box([1.5, 10, 6], [6.5, 16, 11], "#brick"),  # conduit
        box([2, 15.99, 6.5], [6, 16, 10.5], {"up": "#coal"}),
        # enclume
        box([9, 0, 5], [15, 2, 12], "#body"),
        box([10.5, 2, 6.5], [13.5, 6, 10.5], "#body"),
        box([8.5, 6, 4], [15.5, 9.5, 13], {"up": "#top", "*": "#body"}, uv={"up": [3, 0, 13, 16]}),
        box([8, 7, 7.5], [8.5, 9, 9.5], "#body"),  # bigorne
        sprite([9.5, 9.55, 5.5], [14.5, 9.55, 10.5], "#ingot"),
        # tas de charbon
        box([1, 0, 0.5], [6, 2, 2.5], "#coal"),
        sprite([9, 0, 13.5], [15, 6, 13.5], "#tongs", r([12, 3, 13.5], "z", 45)),
    ]
    e += emblem(9.5, 1.5, 5, 5, 3.75, "#front")
    return model(t, e)


def hut_lumberjack():
    """Bûcheron : une souche où la hache est plantée, et un tas de bûches."""
    t = {"particle": "block/oak_log", "bark": "block/oak_log", "ring": "block/oak_log_top", "axe": "item/iron_axe",
         "sbark": "block/spruce_log", "sring": "block/spruce_log_top", "chips": "block/stripped_oak_log",
         "front": "colonie:block/hut_lumberjack_front", "frame": "block/spruce_planks", "moss": "block/moss_block"}
    log = lambda x0, y0, x1, y1: box([x0, y0, 1], [x1, y1, 15], {"north": "#sring", "south": "#sring", "*": "#sbark"},
                                     uv={"north": FULL, "south": FULL, "up": [0, 0, 16, 16]})
    e = [
        box([1.5, 0, 2], [10.5, 9, 11], {"up": "#ring", "down": "#ring", "*": "#bark"}),  # souche
        box([1, 0, 1.5], [11, 2, 11.5], "#bark"),  # racines
        box([3, 9, 4], [6, 9.2, 7], "#moss"),
        sprite([2, 6.5, 6.5], [10, 14.5, 6.5], "#axe", r([6, 10.5, 6.5], "y", 22.5)),
        # tas de bûches
        log(10.5, 0, 13.25, 2.75), log(13.25, 0, 16, 2.75), log(11.9, 2.75, 14.65, 5.5),
        box([2, 0, 12], [9, 0.5, 15.5], "#chips"),  # copeaux
    ]
    e += emblem(3, 3.5, 2, 6, 4.5, "#front")
    return model(t, e)


def hut_miner():
    """Mineur : un wagonnet plein de minerai sur ses rails, une pioche, une lanterne."""
    t = {"particle": "block/spruce_planks", "wood": "block/spruce_planks", "iron": "block/iron_block",
         "rail": "block/rail", "ore": "block/raw_iron_block", "gold": "block/raw_gold_block", "coal": "block/coal_ore",
         "wheel": "block/polished_basalt_top", "pick": "item/iron_pickaxe", "lantern": "block/lantern",
         "post": "block/dark_oak_log", "front": "colonie:block/hut_miner_front", "frame": "block/dark_oak_planks"}
    e = [
        box([0, 0, 0], [16, 0.25, 16], {"up": "#rail", "down": "#rail"}, uv="full"),
        # caisse du wagonnet
        box([2, 1.5, 2], [14, 8, 3], "#wood"),
        box([2, 1.5, 11], [14, 8, 12], "#wood"),
        box([2, 1.5, 3], [3, 8, 11], "#wood"),
        box([13, 1.5, 3], [14, 8, 11], "#wood"),
        box([3, 1.5, 3], [13, 7, 11], {"up": "#coal", "*": "#wood"}),
        box([1.75, 7.5, 1.75], [14.25, 8.25, 12.25], "#iron", skip=("up", "down")),  # cerclage
        box([1.75, 2, 1.75], [14.25, 2.75, 12.25], "#iron", skip=("up", "down")),
        # minerai entassé
        box([4, 7, 4], [9, 9.5, 9], "#ore"),
        box([8, 7, 5], [12, 8.75, 10], "#coal"),
        box([6, 9.5, 5.5], [8, 10.5, 7.5], "#gold"),
        # roues
        box([1.25, 0.25, 3], [2, 3, 5.75], "#wheel"), box([1.25, 0.25, 8.25], [2, 3, 11], "#wheel"),
        box([14, 0.25, 3], [14.75, 3, 5.75], "#wheel"), box([14, 0.25, 8.25], [14.75, 3, 11], "#wheel"),
        sprite([4, 6, 12.25], [12, 14, 12.25], "#pick", r([8, 10, 12.25], "z", 22.5)),
        # poteau et lanterne
        box([14, 0, 13.5], [15.5, 13, 15], "#post"),
        box([11.5, 12, 13.75], [15.5, 13, 14.75], "#post"),
    ]
    e += lantern(12.5, 5, 14.25)  # suspendue sous la potence
    e += emblem(5, 2.5, 2, 6, 4.5, "#front")
    return model(t, e)


def hut_farmer():
    """Fermier : une botte de foin, une caisse de légumes, une citrouille, du blé et une houe."""
    t = {"particle": "block/hay_block_side", "hay": "block/hay_block_side", "haytop": "block/hay_block_top",
         "crate": "block/oak_planks", "dirt": "block/rooted_dirt", "pumpkin": "block/pumpkin_side",
         "ptop": "block/pumpkin_top", "wheat": "block/wheat_stage7", "carrot": "item/carrot", "potato": "item/potato",
         "beet": "item/beetroot", "hoe": "item/iron_hoe", "front": "colonie:block/hut_farmer_front",
         "frame": "block/oak_planks"}
    e = [
        box([0.5, 0, 7], [8.5, 8, 15.5], {"up": "#haytop", "down": "#haytop", "*": "#hay"}),
        # caisse de légumes
        box([8.5, 0, 1], [15.5, 5, 2], "#crate"), box([8.5, 0, 8], [15.5, 5, 9], "#crate"),
        box([8.5, 0, 2], [9.5, 5, 8], "#crate"), box([14.5, 0, 2], [15.5, 5, 8], "#crate"),
        box([9.5, 0, 2], [14.5, 3.5, 8], {"up": "#dirt", "*": "#crate"}),
        sprite([9.5, 3.6, 2.2], [12.5, 3.6, 5.2], "#carrot", r([11, 3.6, 3.7], "y", 22.5)),
        sprite([11.5, 3.7, 4.5], [14.5, 3.7, 7.5], "#potato"),
        sprite([9.75, 3.8, 5], [12.25, 3.8, 7.5], "#beet", r([11, 3.8, 6.25], "y", -22.5)),
        # citrouille
        box([10, 0, 10], [15, 5, 15], {"up": "#ptop", "down": "#ptop", "*": "#pumpkin"}),
        box([12.25, 5, 12.25], [12.75, 6, 12.75], "#crate"),
        # houe
        sprite([1, 2, 6.75], [9, 10, 6.75], "#hoe", r([5, 6, 6.75], "z", -22.5)),
    ]
    e += cross(4.5, 8, 11, 7, 8, "#wheat")  # une gerbe sur le foin
    e += emblem(2.5, 1.75, 7, 6, 4.5, "#front")
    return model(t, e)


def hut_cook():
    """Cuisinier : un four de briques allumé, sa cheminée, la marmite, et la table avec pain et gâteau."""
    t = {"particle": "block/bricks", "brick": "block/bricks", "oven": "block/smoker_front_on",
         "table": "block/stripped_oak_log", "plank": "block/oak_planks", "pot": "block/cauldron_side",
         "pottop": "block/cauldron_top", "soup": "block/brown_mushroom_block", "bread": "item/bread",
         "cake": "block/cake_side", "caketop": "block/cake_top", "apple": "item/apple",
         "front": "colonie:block/hut_cook_front", "frame": "block/spruce_planks"}
    e = [
        box([0, 0, 7], [10, 11, 16], {"north": "#oven", "*": "#brick"}, uv={"north": FULL}),
        box([2, 11, 9.5], [7, 16, 14.5], "#brick"),
        # marmite
        box([10.5, 0, 9], [15.5, 5, 14], {"up": "#pottop", "*": "#pot"}),
        box([11, 4.5, 9.5], [15, 4.75, 13.5], {"up": "#soup"}),
        # table
        box([0.5, 0, 0.5], [2, 7, 2], "#plank"), box([14, 0, 0.5], [15.5, 7, 2], "#plank"),
        box([0.5, 0, 4.5], [2, 7, 6], "#plank"), box([14, 0, 4.5], [15.5, 7, 6], "#plank"),
        box([0, 7, 0], [16, 8.5, 6.5], "#table"),
        sprite([1, 8.55, 0.5], [6, 8.55, 5.5], "#bread", r([3.5, 8.55, 3], "y", 22.5)),
        sprite([5, 8.6, 1], [9, 8.6, 5], "#apple"),
        box([10, 8.5, 1], [14.5, 11.5, 5.5], {"up": "#caketop", "*": "#cake"}),
    ]
    e += emblem(5, 2, 0.5, 6, 4.5, "#front")
    return model(t, e)


def hut_guard():
    """Garde : un râtelier d'armes (épées, arc, arbalète) et une cible d'entraînement."""
    t = {"particle": "block/spruce_log", "log": "block/spruce_log", "plank": "block/spruce_planks",
         "floor": "block/cobblestone", "target": "block/target_side", "ttop": "block/target_top",
         "sword": "item/iron_sword", "sword2": "item/stone_sword", "bow": "item/bow", "crossbow": "item/crossbow_standby",
         "front": "colonie:block/hut_guard_front", "frame": "block/spruce_planks", "straw": "block/hay_block_side"}
    up = lambda x, tex: sprite([x - 3, 1.5, 11], [x + 3, 7.5, 11], tex, r([x, 4.5, 11], "z", 45))
    e = [
        box([0, 0, 0], [16, 1, 16], "#floor"),
        # râtelier
        box([1, 1, 10], [2.5, 15, 12], "#log"), box([13.5, 1, 10], [15, 15, 12], "#log"),
        box([1, 12.5, 10.5], [15, 14, 11.5], "#plank"), box([1, 4.5, 10.5], [15, 5.5, 11.5], "#plank"),
        sprite([1.5, 6.5, 11.75], [7.5, 12.5, 11.75], "#sword", r([4.5, 9.5, 11.75], "z", 45)),
        sprite([5, 6.5, 11.75], [11, 12.5, 11.75], "#sword2", r([8, 9.5, 11.75], "z", 45)),
        sprite([8.5, 6, 11.75], [15, 12.5, 11.75], "#bow"),
        sprite([2.5, 0.5, 11.75], [8.5, 6.5, 11.75], "#crossbow"),
        # cible sur son chevalet
        box([7.25, 1, 3], [8.75, 6, 4.5], "#plank"),
        box([5, 4, 4.5], [11, 5, 5.5], "#plank"),
        box([3.5, 5, 2.5], [12.5, 14, 4.5], {"north": "#target", "south": "#straw", "up": "#ttop", "*": "#straw"},
            uv={"north": FULL}),
    ]
    e += emblem(10, 7.5, 10, 4.5, 3.5, "#front")
    return model(t, e)


def hut_builder():
    """Bâtisseur : un échafaudage, des briques et des pierres empilées, et le plan sur l'établi."""
    t = {"particle": "block/scaffolding_side", "scaf": "block/scaffolding_side", "staf": "block/scaffolding_top",
         "brick": "block/bricks", "stone": "block/stone_bricks", "plank": "block/oak_planks",
         "map": "item/map", "shovel": "item/iron_shovel", "front": "colonie:block/hut_builder_front",
         "frame": "block/oak_planks", "rope": "block/hay_block_top"}
    e = [
        # deux étages d'échafaudage, chacun avec son cadre entier (comme celui du jeu)
        box([0, 0, 8], [8, 8, 16], {"up": "#staf", "down": "#staf", "*": "#scaf"}, uv="full"),
        box([0, 8, 8], [8, 16, 16], {"up": "#staf", "down": "#staf", "*": "#scaf"}, uv="full"),
        box([9, 0, 9], [15.5, 4, 15.5], "#brick"), box([10, 4, 10], [14.5, 6.5, 14.5], "#brick"),
        box([10.5, 0, 1], [15.5, 5, 6], "#stone"), box([11.5, 5, 2], [14.5, 7.5, 5], "#stone"),
        # établi et plan
        box([1, 0, 1], [2.5, 6.5, 2.5], "#plank"), box([7, 0, 1], [8.5, 6.5, 2.5], "#plank"),
        box([1, 0, 5], [2.5, 6.5, 6.5], "#plank"), box([7, 0, 5], [8.5, 6.5, 6.5], "#plank"),
        box([0.5, 6.5, 0.5], [9, 8, 7], "#plank"),
        sprite([1.5, 8.05, 1], [7.5, 8.05, 7], "#map", r([4.5, 8.05, 4], "y", -22.5)),
        sprite([8.5, 4, 7.25], [14.5, 10, 7.25], "#shovel", r([11.5, 7, 7.25], "z", -45)),
    ]
    e += emblem(1.5, 1.5, 1, 6, 4.5, "#front")
    return model(t, e)


def hut_merchant():
    """Marchand : un étal sous un auvent rayé, avec ses marchandises, un tonneau et des sacs."""
    t = {"particle": "block/spruce_planks", "plank": "block/spruce_planks", "top": "block/stripped_spruce_log",
         "red": "block/red_wool", "white": "block/white_wool", "barrel": "block/barrel_side", "btop": "block/barrel_top",
         "sack": "block/brown_wool", "emerald": "item/emerald", "apple": "item/apple", "bread": "item/bread",
         "nugget": "item/gold_nugget", "melon": "item/melon_slice", "frame": "block/dark_oak_planks",
         "board": "block/birch_planks"}
    awn = r([8, 16, 8], "x", -22.5)  # l'auvent descend vers le client
    e = [
        box([0, 0, 1], [16, 8, 7], {"up": "#top", "*": "#plank"}),  # comptoir
        box([0, 8, 0.5], [16, 8.75, 7.5], "#top"),
        # poteaux et auvent rayé
        box([0.25, 8.75, 1], [1.5, 13.75, 2.25], "#plank"), box([14.5, 8.75, 1], [15.75, 13.75, 2.25], "#plank"),
        box([0.25, 0, 13.75], [1.5, 18.5, 15], "#plank"), box([14.5, 0, 13.75], [15.75, 18.5, 15], "#plank"),
    ]
    for i in range(8):
        e.append(box([i * 2, 16.25, 0], [i * 2 + 2, 17, 16], "#red" if i % 2 == 0 else "#white", rot=awn))
    e += [
        # marchandises
        sprite([1, 8.8, 1.5], [5, 8.8, 5.5], "#apple"),
        sprite([4.5, 8.85, 2], [8.5, 8.85, 6], "#bread", r([6.5, 8.85, 4], "y", -22.5)),
        sprite([9, 8.9, 1.5], [12, 8.9, 4.5], "#emerald"),
        sprite([11.5, 8.9, 3.5], [14.5, 8.9, 6.5], "#nugget"),
        sprite([12, 8.95, 0.75], [15, 8.95, 3.75], "#melon", r([13.5, 8.95, 2.25], "y", 22.5)),
        # tonneau et sacs derrière
        box([9, 0, 8.5], [14.5, 8, 13.5], {"up": "#btop", "down": "#btop", "*": "#barrel"}),
        box([2, 0, 8.5], [7, 5, 13], "#sack"), box([3, 5, 9.5], [6, 6, 12], "#sack"),
    ]
    # enseigne : une émeraude peinte sur une planche claire
    e += [
        box([4.5, 1.5, 0.75], [11.5, 6.5, 1], "#frame"),
        box([5, 2, 0.5], [11, 6, 0.75], "#board"),
        sprite([6, 2, 0.45], [10, 6, 0.45], "#emerald"),
    ]
    return model(t, e)


def hut_engineer():
    """Ingénieur : une planche à dessin inclinée avec son plan, une grande roue dentée, des plans roulés, une lanterne."""
    t = {"particle": "block/dark_oak_planks", "plank": "block/dark_oak_planks", "log": "block/stripped_dark_oak_log",
         "board": "block/birch_planks", "map": "item/filled_map", "compass": "item/compass_16",
         "copper": "block/cut_copper", "bolt": "block/copper_block", "hub": "block/dark_oak_log",
         "paper": "block/white_wool", "ribbon": "block/red_wool", "lantern": "block/lantern",
         "tools": "block/barrel_side", "brass": "block/gold_block"}
    tilt = r([8, 9, 7], "x", -22.5)  # la planche penche vers celui qui dessine
    e = [
        # établi : quatre pieds, une traverse, un tiroir
        box([0.5, 0, 1], [2.5, 8, 3], "#log"), box([13.5, 0, 1], [15.5, 8, 3], "#log"),
        box([0.5, 0, 10], [2.5, 8, 12], "#log"), box([13.5, 0, 10], [15.5, 8, 12], "#log"),
        box([2.5, 2, 5.5], [13.5, 3, 7.5], "#log"), box([0.75, 2, 3], [2.25, 3, 10], "#log"),
        box([13.75, 2, 3], [15.25, 3, 10], "#log"),
        box([0, 8, 0.5], [16, 9, 12.5], "#plank"),
        box([9, 5.5, 1.25], [13.5, 8, 9], "#plank"), box([10.75, 6.5, 0.75], [11.75, 7.25, 1.25], "#brass"),
        # planche à dessin et son plan
        box([1, 9.5, 1.5], [11, 10.25, 11.5], "#board", rot=tilt),
        box([1, 10.25, 1.5], [11, 10.75, 2], "#plank", rot=tilt),
        sprite([2, 10.3, 2.5], [10, 10.3, 10.5], "#map", tilt),
        sprite([7, 10.4, 6.5], [10.5, 10.4, 10], "#compass", tilt),
        # plans roulés dans une caisse, sous l'établi
        box([3, 0, 8.5], [8, 3.5, 12.5], "#tools"),
        box([3.75, 3.5, 9.25], [4.75, 6.5, 10.25], "#paper"), box([5.75, 3.5, 10.5], [6.75, 7.25, 11.5], "#paper"),
        box([3.7, 4.75, 9.2], [4.8, 5.25, 10.3], "#ribbon"), box([5.7, 5, 10.45], [6.8, 5.5, 11.55], "#ribbon"),
        # grande roue dentée adossée derrière : deux carrés croisés font huit dents
        box([6.5, 6.5, 13.5], [15.5, 15.5, 14.75], "#copper"),
        box([6.5, 6.5, 13.45], [15.5, 15.5, 14.8], "#copper", rot=r([11, 11, 14], "z", 45)),
        box([8.5, 8.5, 13], [13.5, 13.5, 13.5], "#bolt"),
        box([10, 10, 12.25], [12, 12, 15.5], "#hub"),
        box([10, 0, 14], [12, 10, 15.25], "#log"),  # son montant
    ]
    e += small(lantern(13.5, 9, 3), 13.5, 9, 3, 0.6)
    return model(t, e)


def hut_artisan():
    """Artisan : un établi de charron, une roue de charrette, l'étau, les planches et les outils au mur."""
    t = {"particle": "block/spruce_planks", "log": "block/stripped_spruce_log", "plank": "block/spruce_planks",
         "top": "block/stripped_oak_log", "rim": "block/dark_oak_log", "spoke": "block/oak_planks",
         "iron": "block/iron_block", "birch": "block/birch_planks", "acacia": "block/acacia_planks",
         "axe": "item/iron_axe", "shears": "item/shears", "chips": "block/stripped_birch_log",
         "sign": "block/dark_oak_planks", "stick": "item/stick"}
    e = [
        # établi massif
        box([0.5, 0, 2], [2.5, 7.5, 4], "#log"), box([13.5, 0, 2], [15.5, 7.5, 4], "#log"),
        box([0.5, 0, 9], [2.5, 7.5, 11], "#log"), box([13.5, 0, 9], [15.5, 7.5, 11], "#log"),
        box([1, 1.5, 3], [15, 2.5, 10], "#plank"),  # tablette du bas
        box([0, 7.5, 1], [16, 9, 12], "#top"),
        # planches rangées sous l'établi
        box([9, 2.5, 3], [13, 3.75, 10], "#birch"), box([9.5, 3.75, 3.5], [13, 5, 9.5], "#acacia"),
        # étau de fer et la pièce qu'il serre
        box([11.5, 9, 0.5], [14.5, 11, 2], "#iron"), box([11.5, 9, 3.25], [14.5, 11, 4.75], "#iron"),
        box([12.5, 9.5, -0.5], [13.5, 10.5, 0.5], "#iron"),
        box([12, 9.5, 2], [14, 13, 3.25], "#birch"),
        # copeaux, ciseaux, une baguette tournée
        box([8, 9, 3], [10.5, 9.4, 5], "#chips"), box([7, 9, 5.5], [8.5, 9.25, 7], "#chips"),
        sprite([7, 9.05, 7.25], [11, 9.05, 11.25], "#shears"),
        sprite([10.5, 9.1, 5.5], [15, 9.1, 10], "#stick"),
        # panneau à outils au fond
        box([0, 9, 13.5], [16, 16, 14.5], "#plank"), box([0, 15, 13], [16, 16, 13.5], "#sign"),
        sprite([9, 9.5, 13.4], [14.5, 15, 13.4], "#axe"),
        box([0.5, 0, 13.5], [2, 9, 14.5], "#log"), box([14, 0, 13.5], [15.5, 9, 14.5], "#log"),
    ]
    # la roue de charrette, posée debout sur l'établi : jante à huit pans, rais croisés, moyeu cerclé
    cx, cy, z0, z1 = 4.5, 12.5, 7, 8.25
    for a in (0, 45):
        o = r([cx, cy, 7.5], "z", a)
        w = 1.45  # demi-longueur d'un pan
        d = 0 if a == 0 else 0.02
        e += [
            box([cx - w, cy + 2.5, z0 - d], [cx + w, cy + 3.5, z1 + d], "#rim", rot=o),
            box([cx - w, cy - 3.5, z0 - d], [cx + w, cy - 2.5, z1 + d], "#rim", rot=o),
            box([cx + 2.5, cy - w, z0 - d], [cx + 3.5, cy + w, z1 + d], "#rim", rot=o),
            box([cx - 3.5, cy - w, z0 - d], [cx - 2.5, cy + w, z1 + d], "#rim", rot=o),
            box([cx - 2.5, cy - 0.3, 7.4 - d], [cx + 2.5, cy + 0.3, 7.9 + d], "#spoke", rot=o),
            box([cx - 0.3, cy - 2.5, 7.4 - d], [cx + 0.3, cy + 2.5, 7.9 + d], "#spoke", rot=o),
        ]
    e.append(box([cx - 0.9, cy - 0.9, 6.6], [cx + 0.9, cy + 0.9, 8.6], "#iron"))
    return model(t, e)


def hut_breeder():
    """Éleveur : un box d'écurie sous son toit de bardeaux, la litière, l'abreuvoir, la mangeoire et la selle."""
    t = {"particle": "block/spruce_planks", "post": "block/stripped_spruce_log", "plank": "block/spruce_planks",
         "dark": "block/dark_oak_planks", "hay": "block/hay_block_side", "haytop": "block/hay_block_top",
         "floor": "block/packed_mud", "water": "block/light_blue_concrete", "trough": "block/oak_planks",
         "saddle": "item/saddle", "lead": "item/lead", "shoe": "block/iron_block", "wheat": "item/wheat"}
    left, right = r([8, 16.5, 8], "z", 22.5), r([8, 16.5, 8], "z", -22.5)
    e = [
        box([0, 0, 0], [16, 1, 16], {"up": "#floor", "*": "#plank"}),
        # poteaux et cloisons
        box([0.5, 1, 1], [2, 13.5, 2.5], "#post"), box([14, 1, 1], [15.5, 13.5, 2.5], "#post"),
        box([0.5, 1, 13.5], [2, 13.5, 15], "#post"), box([14, 1, 13.5], [15.5, 13.5, 15], "#post"),
        box([2, 1, 14], [14, 13, 14.75], "#plank"),
        box([0.75, 1, 2.5], [1.5, 7, 13.5], "#plank"), box([14.5, 1, 2.5], [15.25, 7, 13.5], "#plank"),
        box([0.5, 7, 2.5], [1.75, 8, 13.5], "#dark"), box([14.25, 7, 2.5], [15.5, 8, 13.5], "#dark"),
        box([0.5, 12.5, 1.25], [15.5, 13.5, 2.25], "#post"),  # linteau
        # toit à deux pans et son faîtage
        box([-0.5, 15.75, 0], [8, 16.5, 16], "#dark", rot=left), box([8, 15.75, 0], [16.5, 16.5, 16], "#dark", rot=right),
        box([7.25, 15.75, -0.25], [8.75, 17, 16.25], "#post"),
        box([5, 13.5, 14], [11, 15.25, 14.75], "#plank"),
        # demi-porte ouverte à gauche : traverses en croix
        box([2, 1, 1.25], [7.5, 2, 2], "#dark"), box([2, 6, 1.25], [7.5, 7, 2], "#dark"),
        box([2, 2, 1.5], [7.5, 6, 1.9], "#plank"), box([6.5, 2, 1.25], [7.5, 6, 2], "#dark"),
        # bottes de foin
        box([2, 1, 8.5], [7.5, 6, 14], {"up": "#haytop", "down": "#haytop", "*": "#hay"}),
        box([2.5, 6, 9.5], [6.5, 9.5, 13.5], {"up": "#haytop", "down": "#haytop", "*": "#hay"}),
        # abreuvoir
        box([8.75, 1, 3], [13.75, 4, 3.75], "#trough"), box([8.75, 1, 7.25], [13.75, 4, 8], "#trough"),
        box([8.75, 1, 3.75], [9.5, 4, 7.25], "#trough"), box([13, 1, 3.75], [13.75, 4, 7.25], "#trough"),
        box([9.5, 1, 3.75], [13, 3.4, 7.25], {"up": "#water"}),
        # selle et longe accrochées au fond, gerbe de blé sur le foin
        sprite([8, 6.5, 13.9], [13.5, 12, 13.9], "#saddle"),
        sprite([14.4, 7.5, 5], [14.4, 12.5, 10], "#lead"),
        sprite([2.5, 9.6, 9.5], [6.5, 9.6, 13.5], "#wheat"),
        # fer à cheval cloué au linteau
        box([7, 12, 1], [7.5, 13.5, 1.25], "#shoe"), box([8.5, 12, 1], [9, 13.5, 1.25], "#shoe"),
        box([7, 13.5, 1], [9, 14, 1.25], "#shoe"),
    ]
    return model(t, e)


# ---------------------------------------------------------------- comptoir

def trade_counter():
    """La balance du marchand : un tapis rouge frangé d'or, un pied de laiton, le fléau et ses deux plateaux pendus,
    un poids sur l'un, une émeraude et des pièces sur l'autre, une pile de pièces et le livre de comptes."""
    t = {"particle": "block/gold_block", "cloth": "block/red_wool", "fringe": "block/gold_block",
         "brass": "block/gold_block", "weight": "block/iron_block",
         "gem": "block/emerald_block", "book": "block/spruce_planks", "page": "block/white_wool"}
    e = [
        box([1, 0, 1], [15, 0.5, 15], "#fringe"),
        box([1.5, 0.5, 1.5], [14.5, 0.75, 14.5], "#cloth"),
        # le pied, la colonne et le fléau
        box([5.5, 0.75, 6.5], [10.5, 1.75, 11.5], "#brass"),
        box([7.25, 1.75, 8.25], [8.75, 12, 9.75], "#brass"),
        box([1.75, 11, 8.5], [14.25, 12, 9.5], "#brass"),
        box([7.5, 12, 8.5], [8.5, 13, 9.5], "#gem"),
    ]
    for x in (3, 13):  # deux chaînettes par plateau, puis le plateau et son rebord
        for dx in (-1.75, 1.5):
            e.append(box([x + dx, 5.5, 8.875], [x + dx + 0.25, 11, 9.125], "#weight"))
        e += [
            box([x - 2.25, 5, 6.75], [x + 2.25, 5.5, 11.25], "#brass"),
            box([x - 2.25, 5.5, 6.75], [x + 2.25, 6, 7.25], "#brass"),
            box([x - 2.25, 5.5, 10.75], [x + 2.25, 6, 11.25], "#brass"),
        ]
    e += [
        box([2, 5.5, 8], [4, 7.5, 10], "#weight"),  # le poids
        box([12.25, 5.5, 8.25], [13.75, 7, 9.75], "#gem"),  # la marchandise
        # devant : une pile de pièces, deux pièces tombées, le livre de comptes ouvert
        box([2.5, 0.75, 2.5], [4.5, 2.5, 4.5], "#brass"),
        box([5, 0.75, 3], [6.5, 1.1, 4.5], "#brass"),
        box([9, 0.75, 2.25], [14, 1.1, 5.5], "#book"),
        box([9.25, 1.1, 2.5], [13.75, 1.4, 5.25], "#page"),
    ]
    return model(t, e)


# ---------------------------------------------------------------- cimetière

def cemetery():
    """La croix du cimetière : une croix de pierre sur son socle moussu, une lanterne des âmes, des fleurs."""
    t = {"particle": "block/stone_bricks", "base": "block/mossy_stone_bricks", "stone": "block/chiseled_stone_bricks",
         "cross": "block/polished_andesite", "lantern": "block/soul_lantern", "rose": "block/poppy",
         "lily": "block/lily_of_the_valley", "bars": "block/iron_bars", "candle": "block/candle_lit"}
    e = [
        box([1, 0, 1], [15, 2, 15], "#base"),
        box([4, 2, 4], [12, 4, 12], "#stone"),
        box([6.5, 4, 6.5], [9.5, 16, 9.5], "#cross"),  # fût
        box([3, 10.5, 6.5], [13, 13.5, 9.5], "#cross"),  # bras
        box([7, 11, 6.25], [9, 13, 6.5], "#stone"),  # croisillon sculpté
        # grille de fer de chaque côté
        sprite([0.5, 2, 1], [0.5, 9, 15], "#bars"),
        sprite([15.5, 2, 1], [15.5, 9, 15], "#bars"),
    ]
    e += lantern(12.5, 2, 3)
    e += cross(3, 2, 3, 4, 5, "#rose")
    e += cross(3.5, 2, 12.5, 4, 5, "#lily")
    e += candle(12.5, 2, 12.5)
    return model(t, e)


def grave():
    """La pierre tombale : une stèle arrondie, une croix gravée, de la mousse et quelques fleurs."""
    t = {"particle": "colonie:block/grave", "stone": "colonie:block/grave", "carve": "block/polished_blackstone",
         "moss": "block/moss_block", "rose": "block/poppy", "flower": "block/cornflower",
         "candle": "block/candle_lit"}
    e = [
        box([2, 0, 4.5], [14, 2, 11.5], "#stone"),  # socle
        box([4, 2, 6], [12, 11, 10], "#stone"),  # stèle
        box([4.75, 11, 6], [11.25, 12.5, 10], "#stone"),  # haut arrondi
        box([6, 12.5, 6], [10, 13.5, 10], "#stone"),
        box([7, 13.5, 6], [9, 14, 10], "#stone"),
        # croix gravée sur le devant
        box([7.25, 4, 5.85], [8.75, 10, 6], "#carve", skip=("south",)),
        box([6, 7.75, 5.85], [10, 9.25, 6], "#carve", skip=("south",)),
        # mousse sur le socle et au pied de la stèle
        box([2.25, 2, 9], [6, 2.25, 11.25], "#moss"),
        box([10, 2, 4.75], [13.75, 2.25, 6], "#moss"),
        box([11, 2, 9.5], [12.5, 3.5, 10.5], "#moss"),
    ]
    e += cross(3.5, 2, 5.5, 3, 4, "#rose")
    e += cross(5.25, 2, 5, 2.5, 3.5, "#flower")
    e += candle(12, 2.25, 5.25)
    return model(t, e)


# ---------------------------------------------------------------- les guildes

OAK, DARK, IRON, GOLD = "block/spruce_planks", "block/dark_oak_planks", "block/iron_block", "block/gold_block"


def contract_board(seed):
    """Un pan du tableau des contrats, contre le mur : liège, avis de toutes tailles, punaises et sceaux de cire."""
    t = {"particle": OAK, "cork": "block/stripped_spruce_log", "paper": "block/quartz_block_bottom", "old": "block/birch_planks",
         "ink": "block/gray_concrete", "pin": "block/red_concrete", "gold": GOLD}
    e = [box([0, 0, 14], [16, 16, 16], "#cork")]
    layouts = [
        [(1, 8, 6, 7, "#paper"), (8.5, 9, 6, 6, "#old"), (2, 1, 5, 6, "#old"), (8.5, 1, 6.5, 7, "#paper")],
        [(1, 1, 7, 9, "#paper"), (9, 7.5, 6, 8, "#paper"), (2, 11, 5, 4, "#old"), (9.5, 1, 5, 5.5, "#old")],
        [(1.5, 6, 6, 9, "#old"), (9, 10, 6, 5, "#paper"), (8.5, 1, 6, 8, "#paper"), (2, 1, 5, 4, "#paper")],
    ]
    for i, (x, y, w, h, tex) in enumerate(layouts[seed]):
        z = 13.75 - (i % 2) * 0.15
        e.append(box([x, y, z], [x + w, y + h, z + 0.2], tex))
        for k in range(int((h - 2.5) / 1.25)):  # les lignes d'écriture, la première plus courte et plus grasse
            yy = y + h - 2 - k * 1.25
            e.append(box([x + 0.8 + (1 if k == 0 else 0), yy - (0.25 if k == 0 else 0), z - 0.05],
                         [x + w - 0.8 - (1 if k == 0 else (k * 0.7) % 1.8), yy + 0.35, z], "#ink", skip=("south",)))
        e.append(box([x + w / 2 - 0.4, y + h - 0.9, z - 0.6], [x + w / 2 + 0.4, y + h - 0.1, z], "#pin"))
        if i % 2 == seed % 2:  # sceau : contrat important
            e.append(box([x + w - 1.8, y + 0.4, z - 0.3], [x + w - 0.5, y + 1.7, z], "#gold" if i == 0 else "#pin"))
    return model(t, e)


def weapon_rack():
    """Râtelier mural : deux épées croisées sous un bouclier rond, une hache et une lance de chaque côté."""
    t = {"particle": DARK, "wood": DARK, "iron": IRON, "gold": GOLD, "red": "block/red_concrete", "haft": OAK,
         "sword": "item/iron_sword", "axe": "item/iron_axe"}
    e = [
        box([0, 2, 15], [16, 4, 16], "#wood"), box([0, 12, 15], [16, 14, 16], "#wood"),
        sprite([1, 1, 14.4], [15, 15, 14.4], "#sword"),
        {"from": [1, 1, 14.1], "to": [15, 15, 14.1], "faces": {
            "north": {"texture": "#sword", "uv": [0, 0, 16, 16]}, "south": {"texture": "#sword", "uv": [16, 0, 0, 16]}}},
        # le bouclier
        box([5, 4, 13], [11, 12, 14], "#iron"), box([4, 5, 13], [12, 11, 14], "#iron"),
        box([5.5, 5, 12.75], [10.5, 11, 13], "#red"),
        box([7.5, 4.5, 12.5], [8.5, 11.5, 12.75], "#gold"), box([5, 7.5, 12.5], [11, 8.5, 12.75], "#gold"),
        box([7, 7, 12], [9, 9, 12.5], "#iron"),
    ]
    for x in (0.5, 14.5):
        e += [box([x, 0, 14], [x + 1, 14, 15], "#haft"), box([x - 0.5, 13, 13.9], [x + 1.5, 15, 15.1], "#iron"),
              box([x, 15, 14.1], [x + 1, 16, 14.9], "#iron")]
    return model(t, e)


def mug(x, z, side=1):
    """Une chope cerclée, pleine, sa mousse qui déborde."""
    return [
        box([x - 1.5, 0, z - 1.5], [x + 1.5, 4, z + 1.5], "#wood"),
        box([x - 1.7, 0.6, z - 1.7], [x + 1.7, 1.1, z + 1.7], "#iron"),
        box([x - 1.7, 2.8, z - 1.7], [x + 1.7, 3.3, z + 1.7], "#iron"),
        box([x - 1.6, 3.9, z - 1.6], [x + 1.2, 4.7, z + 1.3], "#foam"),
        box([x + side * 1.5 - (0 if side > 0 else 1.4), 1, z - 0.4], [x + side * 1.5 + (1.4 if side > 0 else 0), 1.6, z + 0.4], "#wood"),
        box([x + side * 1.5 - (0 if side > 0 else 1.4), 2.8, z - 0.4], [x + side * 1.5 + (1.4 if side > 0 else 0), 3.4, z + 0.4], "#wood"),
        box([x + side * 2.4 - (0 if side > 0 else 0.5), 1.6, z - 0.4], [x + side * 2.4 + (0.5 if side > 0 else 0), 2.8, z + 0.4], "#wood"),
    ]


def tankards(n):
    """Ce qui traîne sur une table d'auberge : chopes, assiette et pain, ou carte et dés."""
    t = {"particle": OAK, "wood": "block/stripped_spruce_log", "iron": IRON, "foam": "block/white_wool", "plate": "block/smooth_stone",
         "bread": "block/hay_block_side", "meat": "block/brown_terracotta", "paper": "block/birch_planks",
         "ink": "block/red_concrete", "dice": "block/quartz_block_side"}
    if n == 0:
        e = mug(4, 4) + mug(12, 11, -1) + [
            box([8.5, 0, 2], [14.5, 0.5, 7], "#plate"), box([9.5, 0.5, 3], [13.5, 2.3, 5.8], "#bread"),
            box([10.2, 2.3, 3.4], [12.8, 2.8, 5.4], "#bread")]
    elif n == 1:
        e = mug(12, 4) + [
            box([1, 0, 6], [10, 0.15, 14], "#paper"), box([2, 0.15, 8], [6, 0.25, 8.4], "#ink"),
            box([5.6, 0.15, 8.4], [6, 0.25, 11], "#ink"), box([6, 0.15, 10.6], [8.4, 0.25, 11], "#ink"),
            box([12, 0, 10], [13, 1, 11], "#dice"), box([13.4, 0, 12], [14.4, 1, 13], "#dice")]
    else:
        e = mug(4, 11) + mug(8, 13, -1) + mug(12.5, 9) + [
            box([3, 0, 2], [10, 0.5, 7], "#plate"), box([4.5, 0.5, 3], [8.5, 2.6, 6], "#meat"), box([8.5, 1.2, 4.1], [11, 1.9, 4.8], "#dice")]
    return model(t, e)


def guild_chandelier():
    """Le grand lustre : une roue de chariot de trois blocs, pendue par ses chaînes, douze bougies dessus."""
    t = {"particle": DARK, "wood": DARK, "iron": IRON, "candle": "block/candle_lit"}
    e = [box([-14, 4, 7], [30, 6, 9], "#wood"), box([7, 4, -14], [9, 6, 30], "#wood"),
         box([5, 3, 5], [11, 7, 11], "#wood"), box([6, 7, 6], [10, 8, 10], "#iron"), box([7.25, 8, 7.25], [8.75, 16, 8.75], "#iron"),
         box([6.5, 1.5, 6.5], [9.5, 3, 9.5], "#iron")]
    # la jante, à huit pans
    e += [box([0, 3.5, -15], [16, 6.5, -12.5], "#wood"), box([0, 3.5, 28.5], [16, 6.5, 31], "#wood"),
          box([-15, 3.5, 0], [-12.5, 6.5, 16], "#wood"), box([28.5, 3.5, 0], [31, 6.5, 16], "#wood")]
    for sx in (-1, 1):
        for sz in (-1, 1):
            cx, cz = 8 + sx * 14.75, 8 + sz * 14.75
            e.append(box([cx - 9.6, 3.5, cz - 1.25], [cx + 9.6, 6.5, cz + 1.25], "#wood",
                         rot=r([cx, 5, cz], "y", 45 if sx * sz > 0 else -45)))
    for x, z in ((-13.75, 2), (-13.75, 14), (29.75, 2), (29.75, 14), (2, -13.75), (14, -13.75), (2, 29.75), (14, 29.75),
                 (-7, -7), (23, -7), (-7, 23), (23, 23)):
        e += [box([x - 1.5, 6.5, z - 1.5], [x + 1.5, 7, z + 1.5], "#iron")] + candle(x, 7, z)
    # les rotations ne doivent pas sortir le bloc de ses bornes (-16..32)
    for el in e:
        for k in ("from", "to"):
            el[k] = [max(-16, min(32, v)) for v in el[k]]
    return model(t, e)


def coins(x, z, n, tex="#gold"):
    """Une pile de pièces, un peu de travers."""
    return [box([x - 1.2 + (i * 7 % 3) * 0.15, i * 0.5, z - 1.2 + (i * 5 % 3) * 0.15],
                [x + 1.2 + (i * 7 % 3) * 0.15, i * 0.5 + 0.42, z + 1.2 + (i * 5 % 3) * 0.15], tex) for i in range(n)]


def coin_piles():
    """La caisse du changeur : piles de pièces d'or et de cuivre, une bourse ouverte, un boulier."""
    t = {"particle": GOLD, "gold": GOLD, "copper": "block/copper_block", "silver": IRON, "bag": "block/brown_wool",
         "cord": "block/red_wool", "wood": DARK}
    e = []
    for x, z, n, tex in ((2.5, 3, 8, "#gold"), (5.4, 3, 5, "#gold"), (2.5, 6, 4, "#copper"), (5.4, 6, 9, "#silver"), (8.4, 3.2, 3, "#copper")):
        e += coins(x, z, n, tex)
    e += [box([9.5, 0, 7], [14.5, 3.5, 12], "#bag"), box([10.2, 3.5, 7.7], [13.8, 4.5, 11.3], "#bag"),
          box([10, 3.3, 7.5], [14, 3.7, 11.5], "#cord"), box([10.8, 4.4, 8.3], [13.2, 4.9, 10.7], "#gold"),
          box([12, 0, 4.4], [14, 0.4, 6.4], "#gold")]
    e += [box([1, 0, 10], [8, 0.8, 10.8], "#wood"), box([1, 4.6, 10], [8, 5.4, 10.8], "#wood"),
          box([1, 0.8, 10], [1.8, 4.6, 10.8], "#wood"), box([7.2, 0.8, 10], [8, 4.6, 10.8], "#wood")]
    for i, y in enumerate((1.4, 2.6, 3.8)):
        e.append(box([1.8, y, 10.3], [7.2, y + 0.2, 10.5], "#silver"))
        for k in range(3):
            x = 2 + k * 1.1 + (i + k) % 2 * 1.6
            e.append(box([x, y - 0.35, 9.95], [x + 0.8, y + 0.55, 10.85], "#cord" if i % 2 else "#gold"))
    return model(t, e)


def reception_bell():
    """L'accueil : la sonnette de laiton, le registre ouvert, l'encrier et sa plume. On y appelle le maître."""
    t = {"particle": GOLD, "gold": GOLD, "wood": DARK, "cover": "block/red_wool", "page": "block/quartz_block_bottom",
         "ink": "block/gray_concrete", "glass": "block/black_concrete", "feather": "item/feather"}
    e = [box([1, 0, 2.5], [6.5, 1, 8], "#wood"), box([1.75, 1, 3.25], [5.75, 2.5, 7.25], "#gold"),
         box([2.25, 2.5, 3.75], [5.25, 3.5, 6.75], "#gold"), box([3.4, 3.5, 4.9], [4.1, 4.4, 5.6], "#wood"),
         box([7.5, 0, 5], [15.5, 0.4, 14], "#cover"), box([7.9, 0.4, 5.4], [11.4, 1, 13.6], "#page"),
         box([11.6, 0.4, 5.4], [15.1, 1, 13.6], "#page")]
    for k in range(5):
        for x in (8.4, 12.1):
            e.append(box([x, 1, 6.4 + k * 1.4], [x + 2.6 - (k % 2) * 0.7, 1.05, 6.8 + k * 1.4], "#ink", faces=("up",)))
    e += [box([2.5, 0, 10.5], [5, 2.2, 13], "#glass"), sprite([2, 2, 11.75], [7, 8, 11.75], "#feather")]
    return model(t, e)


def hanging_sign(kind):
    """L'enseigne en potence : bras de fer forgé, deux chaînettes, écu de bois peint (épées croisées ou bourse d'or)."""
    red = kind == "adventurers"
    t = {"particle": DARK, "iron": "block/anvil", "wood": DARK, "field": "block/red_concrete" if red else "block/blue_concrete",
         "gold": GOLD, "steel": IRON}
    e = [box([7, 12, 0], [9, 13.5, 16], "#iron"), box([7, 5, 15], [9, 15, 16], "#iron"), box([7.5, 13.5, 0], [8.5, 15, 1.5], "#gold"),
         box([7.25, 6, 12.8], [8.75, 12, 14.2], "#iron", rot=r([8, 9, 13.5], "x", -45))]
    for z in (2, 9.6):
        e.append(box([7.75, 10, z], [8.25, 12, z + 0.5], "#steel"))
    # l'écu, visible des deux côtés de la rue
    for y0, y1, z0, z1 in ((3, 10, 0.5, 11.5), (0, 3, 1.5, 10.5), (-2, 0, 3, 9), (-3.5, -2, 4.75, 7.25)):
        e.append(box([7.25, y0, z0], [8.75, y1, z1], "#wood"))
        e.append(box([7, max(y0, -2.7) + (0 if y0 > -3 else 0), z0 + 0.8], [9, y1 - (0.8 if y1 == 10 else 0), z1 - 0.8], "#field"))
    if red:
        for a in (45, -45):
            rot = r([8, 4, 6], "x", a)
            e += [box([6.7, 0.5, 5.5], [9.3, 9, 6.5], "#steel", rot=rot), box([6.6, 0, 4.2], [9.4, 0.9, 7.8], "#gold", rot=rot),
                  box([6.65, -1.8, 5.6], [9.35, 0, 6.4], "#wood", rot=rot)]
    else:
        e += [box([6.6, 1, 3], [9.4, 5.5, 9], "#gold"), box([6.7, 0.2, 3.8], [9.3, 1, 8.2], "#gold"), box([6.7, 5.5, 4], [9.3, 6.4, 8], "#gold"),
              box([6.5, 6.4, 4.6], [9.5, 7.1, 7.4], "#wood"), box([6.7, 7.1, 4], [9.3, 8.4, 8], "#gold")]
    return model(t, e)


def trophy():
    """Trophée de chasse : la tête d'une bête cornue des donjons, sur son écusson."""
    t = {"particle": DARK, "wood": DARK, "fur": "block/brown_wool", "dark": "block/black_wool", "horn": "block/bone_block_side",
         "eye": "block/red_concrete", "gold": GOLD}
    e = [box([3, 2, 15], [13, 14, 16], "#wood"), box([4.5, 0.5, 15], [11.5, 2, 16], "#wood"), box([5.5, 1, 14.8], [10.5, 2, 15], "#gold"),
         box([5, 4, 10], [11, 11, 15], "#fur"), box([4.5, 5.5, 6], [11.5, 11.5, 11], "#fur"), box([5.5, 5, 2.5], [10.5, 8.5, 6], "#fur"),
         box([5.8, 6.8, 2.2], [10.2, 8.6, 3.2], "#dark"), box([5.8, 4.2, 3], [10.2, 5, 7], "#dark"),
         box([4.4, 8.8, 5.8], [6.2, 9.8, 7], "#eye"), box([9.8, 8.8, 5.8], [11.6, 9.8, 7], "#eye"),
         box([6, 3.9, 2.6], [6.7, 5.6, 3.2], "#horn"), box([9.3, 3.9, 2.6], [10, 5.6, 3.2], "#horn")]
    for s in (-1, 1):
        m = lambda a, b: (8 + s * a, 8 + s * b) if s > 0 else (8 + s * b, 8 + s * a)
        for (a, b), y0, y1, z0, z1 in (((3, 6), 10, 12, 7.5, 9.5), ((5, 7), 11, 14.5, 7.2, 9), ((6, 7.6), 14, 17, 5.8, 7.6), ((6.2, 7.2), 16, 18, 4, 6)):
            x0, x1 = m(a, b)
            e.append(box([x0, y0, z0], [x1, y1, z1], "#horn"))
        x0, x1 = m(3.5, 5.5)
        e.append(box([x0, 8.5, 9], [x1, 10, 11], "#dark"))
    return model(t, e)


def goods_crate(n):
    """Une caisse ouverte de marchandises : pommes, étoffes roulées ou fioles."""
    t = {"particle": OAK, "wood": OAK, "edge": DARK, "straw": "block/hay_block_top", "a": ("block/red_concrete", "block/blue_wool", "block/lime_stained_glass")[n],
         "b": ("block/lime_concrete", "block/yellow_wool", "block/purple_concrete")[n], "c": ("block/orange_concrete", "block/red_wool", "block/light_blue_concrete")[n],
         "cork": DARK}
    e = [box([1, 0, 1], [15, 1, 15], "#wood"), box([1, 1, 1], [15, 9, 2], "#wood"), box([1, 1, 14], [15, 9, 15], "#wood"),
         box([1, 1, 2], [2, 9, 14], "#wood"), box([14, 1, 2], [15, 9, 14], "#wood"), box([2, 1, 2], [14, 7, 14], "#straw")]
    for x in (0.5, 14):
        for z in (0.5, 14):
            e.append(box([x, 0, z], [x + 1.5, 10, z + 1.5], "#edge"))
    e += [box([2, 3.5, 0.6], [14, 5, 1], "#edge"), box([2, 3.5, 15], [14, 5, 15.4], "#edge")]
    tex = ("#a", "#b", "#c")
    if n == 0:
        for i in range(12):
            x, z = 2.6 + (i % 4) * 2.9, 2.8 + (i // 4) * 3.8
            y = 6.5 + (i * 5 % 3) * 0.6
            e += [box([x, y, z], [x + 2.5, y + 2.5, z + 2.5], tex[(i * 7) % 3]), box([x + 1.1, y + 2.5, z + 1.1], [x + 1.4, y + 3.1, z + 1.4], "#edge")]
    elif n == 1:
        for i in range(4):
            x = 2.3 + i * 2.95
            e += [box([x, 7, 0], [x + 2.6, 9.6, 16], tex[i % 3]), box([x + 0.9, 7.9, -0.3], [x + 1.7, 8.7, 16.3], "#cork")]
        for i in range(3):
            e.append(box([3.7 + i * 2.95, 9.6, 1], [6.3 + i * 2.95, 12.2, 15], tex[(i + 1) % 3]))
    else:
        for i in range(9):
            x, z = 3 + (i % 3) * 3.7, 3 + (i // 3) * 3.7
            e += [box([x, 7, z], [x + 2.6, 9.8, z + 2.6], tex[(i * 2 + i // 3) % 3]), box([x + 0.8, 9.8, z + 0.8], [x + 1.8, 11.4, z + 1.8], tex[(i * 2 + i // 3) % 3]),
                  box([x + 0.7, 11.4, z + 0.7], [x + 1.9, 12, z + 1.9], "#cork")]
    return model(t, e)


GUILD_BLOCKS = {  # bloc -> ses variantes (tirées au hasard d'après la position), recette (motif, clés)
    "contract_board": ([lambda i=i: contract_board(i) for i in range(3)], ["SPS", "PPP"], {"S": "stick", "P": "paper"}),
    "weapon_rack": ([weapon_rack], ["SIS", " S "], {"S": "stick", "I": "iron_sword"}),
    "tankards": ([lambda i=i: tankards(i) for i in range(3)], ["S S", "SSS"], {"S": "stick"}),
    "guild_chandelier": ([guild_chandelier], [" C ", "BSB", "SBS"], {"C": "chain", "B": "candle", "S": "stick"}),
    "coin_piles": ([coin_piles], ["GGG", " L "], {"G": "gold_nugget", "L": "leather"}),
    "reception_bell": ([reception_bell], [" G ", "BSF"], {"G": "gold_ingot", "B": "book", "S": "stick", "F": "feather"}),
    "guild_sign_adventurers": ([lambda: hanging_sign("adventurers")], ["CCS", " R "], {"C": "chain", "S": "stick", "R": "shield"}),
    "guild_sign_merchants": ([lambda: hanging_sign("merchants")], ["CCS", " G "], {"C": "chain", "S": "stick", "G": "gold_ingot"}),
    "trophy": ([trophy], ["BLB", " S "], {"B": "bone", "L": "leather", "S": "stick"}),
    "goods_crate": ([lambda i=i: goods_crate(i) for i in range(3)], ["S S", "SWS"], {"S": "stick", "W": "wheat"}),
}


def guild_files():
    """États, objets, butin (le bloc lui-même) et recettes des meubles des guildes."""
    res = os.path.join(ROOT, "..", "..")
    data = os.path.join(res, "..", "..", "data", "colonie")

    def dump(path, obj):
        with open(path, "w", encoding="utf-8") as f:
            json.dump(obj, f, ensure_ascii=False, indent=1)
            f.write("\n")

    for name, (variants, pattern, key) in GUILD_BLOCKS.items():
        ids = [name if i == 0 else f"{name}_{i}" for i in range(len(variants))]
        for mid, fn in zip(ids, variants):
            dump(os.path.join(ROOT, mid + ".json"), fn())
        states = {}
        for i, d in enumerate(("north", "east", "south", "west")):
            v = [{"model": f"colonie:block/{m}", **({"y": i * 90} if i else {})} for m in ids]
            states[f"facing={d}"] = v if len(v) > 1 else v[0]
        dump(os.path.join(res, "blockstates", name + ".json"), {"variants": states})
        item = {"parent": f"colonie:block/{name}"}
        if name == "guild_chandelier":  # trois blocs de large : réduit dans l'inventaire
            item["display"] = {"gui": {"rotation": [30, 225, 0], "scale": [0.22, 0.22, 0.22]},
                               "firstperson_righthand": {"scale": [0.15, 0.15, 0.15]}, "thirdperson_righthand": {"scale": [0.15, 0.15, 0.15]},
                               "ground": {"scale": [0.12, 0.12, 0.12]}, "fixed": {"scale": [0.3, 0.3, 0.3]}}
        dump(os.path.join(res, "models", "item", name + ".json"), item)
        dump(os.path.join(data, "loot_table", "blocks", name + ".json"), {"type": "minecraft:block", "pools": [{
            "rolls": 1.0, "bonus_rolls": 0.0, "entries": [{"type": "minecraft:item", "name": f"colonie:{name}"}],
            "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
        dump(os.path.join(data, "recipe", name + ".json"), {"type": "minecraft:crafting_shaped", "category": "misc", "pattern": pattern,
             "key": {k: {"item": f"minecraft:{v}"} for k, v in key.items()}, "result": {"id": f"colonie:{name}", "count": 1}})
        print("écrit", name)


MODELS = {
    "town_hall": town_hall, "hut_smith": hut_smith, "hut_lumberjack": hut_lumberjack, "hut_miner": hut_miner,
    "hut_farmer": hut_farmer, "hut_cook": hut_cook, "hut_guard": hut_guard, "hut_builder": hut_builder,
    "hut_merchant": hut_merchant, "hut_engineer": hut_engineer, "hut_artisan": hut_artisan, "hut_breeder": hut_breeder,
    "cemetery": cemetery, "grave": grave, "trade_counter": trade_counter,
}

if __name__ == "__main__":
    for name, fn in MODELS.items():
        path = os.path.join(ROOT, name + ".json")
        with open(path, "w", encoding="utf-8") as f:
            json.dump(fn(), f, ensure_ascii=False, indent=1)
            f.write("\n")
        print("écrit", os.path.relpath(path))
    guild_files()
