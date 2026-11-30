#!/usr/bin/env python3
"""Génère les JSON de ressources (blockstates, modèles, loot tables, recettes, langues)."""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "src/main/resources"
ASSETS = ROOT / "assets/colonie"
DATA = ROOT / "data/colonie"
MOD = "colonie"


def dump(path: Path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


BLOCKS = {
    # nom : (texture front, texture side, texture top)
    "town_hall": ("town_hall_front", "town_hall_side", "town_hall_top"),
    "hut_lumberjack": ("hut_lumberjack_front", "hut_side", "hut_top"),
    "hut_miner": ("hut_miner_front", "hut_side", "hut_top"),
    "hut_farmer": ("hut_farmer_front", "hut_side", "hut_top"),
}

for name, (front, side, top) in BLOCKS.items():
    dump(ASSETS / f"blockstates/{name}.json", {
        "variants": {
            "facing=north": {"model": f"{MOD}:block/{name}"},
            "facing=east": {"model": f"{MOD}:block/{name}", "y": 90},
            "facing=south": {"model": f"{MOD}:block/{name}", "y": 180},
            "facing=west": {"model": f"{MOD}:block/{name}", "y": 270},
        }
    })
    dump(ASSETS / f"models/block/{name}.json", {
        "parent": "minecraft:block/orientable",
        "textures": {
            "front": f"{MOD}:block/{front}",
            "side": f"{MOD}:block/{side}",
            "top": f"{MOD}:block/{top}",
        },
    })
    dump(ASSETS / f"models/item/{name}.json", {"parent": f"{MOD}:block/{name}"})
    dump(DATA / f"loot_table/blocks/{name}.json", {
        "type": "minecraft:block",
        "pools": [{
            "rolls": 1.0,
            "bonus_rolls": 0.0,
            "entries": [{"type": "minecraft:item", "name": f"{MOD}:{name}"}],
            "conditions": [{"condition": "minecraft:survives_explosion"}],
        }],
    })

# oeuf de spawn
dump(ASSETS / "models/item/colonist_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})

# bloc "mineable" à la hache
dump(ROOT / "data/minecraft/tags/block/mineable/axe.json", {
    "replace": False,
    "values": [f"{MOD}:{n}" for n in BLOCKS],
})

# recettes
def shaped(name, pattern, key):
    dump(DATA / f"recipe/{name}.json", {
        "type": "minecraft:crafting_shaped",
        "category": "misc",
        "pattern": pattern,
        "key": key,
        "result": {"id": f"{MOD}:{name}", "count": 1},
    })


shaped("town_hall", ["BBB", "BCB", "PPP"], {
    "B": {"item": "minecraft:bricks"},
    "C": {"item": "minecraft:chest"},
    "P": {"tag": "minecraft:planks"},
})
for hut, tool in (("hut_lumberjack", "minecraft:stone_axe"),
                  ("hut_miner", "minecraft:stone_pickaxe"),
                  ("hut_farmer", "minecraft:stone_hoe")):
    shaped(hut, ["PPP", "PTP", "PPP"], {
        "P": {"tag": "minecraft:planks"},
        "T": {"item": tool},
    })

# langues
FR = {
    "itemGroup.colonie": "Colonie",
    "block.colonie.town_hall": "Hôtel de ville",
    "block.colonie.hut_lumberjack": "Hutte de bûcheron",
    "block.colonie.hut_miner": "Hutte de mineur",
    "block.colonie.hut_farmer": "Hutte de fermier",
    "entity.colonie.colonist": "Colon",
    "item.colonie.colonist_spawn_egg": "Œuf d'apparition de colon",
    "container.colonie.town_hall": "Hôtel de ville",
    "job.colonie.lumberjack": "Bûcheron",
    "job.colonie.miner": "Mineur",
    "job.colonie.farmer": "Fermier",
    "job.colonie.none": "Sans emploi",
    "msg.colonie.no_town_hall": "Aucun hôtel de ville à moins de %s blocs : cette hutte restera inactive.",
    "msg.colonie.no_worker": "aucun colon assigné",
    "msg.colonie.hut_info": "%s – %s",
    "msg.colonie.town_hall_status": "Colons : %s/%s – Huttes : %s",
    "msg.colonie.colonist_info": "%s (%s) – sac : %s/%s emplacements",
}
EN = {
    "itemGroup.colonie": "Colony",
    "block.colonie.town_hall": "Town Hall",
    "block.colonie.hut_lumberjack": "Lumberjack's Hut",
    "block.colonie.hut_miner": "Miner's Hut",
    "block.colonie.hut_farmer": "Farmer's Hut",
    "entity.colonie.colonist": "Colonist",
    "item.colonie.colonist_spawn_egg": "Colonist Spawn Egg",
    "container.colonie.town_hall": "Town Hall",
    "job.colonie.lumberjack": "Lumberjack",
    "job.colonie.miner": "Miner",
    "job.colonie.farmer": "Farmer",
    "job.colonie.none": "Unemployed",
    "msg.colonie.no_town_hall": "No Town Hall within %s blocks: this hut will stay inactive.",
    "msg.colonie.no_worker": "no worker assigned",
    "msg.colonie.hut_info": "%s – %s",
    "msg.colonie.town_hall_status": "Colonists: %s/%s – Huts: %s",
    "msg.colonie.colonist_info": "%s (%s) – bag: %s/%s slots",
}
dump(ASSETS / "lang/fr_fr.json", FR)
dump(ASSETS / "lang/en_us.json", EN)
print("ok")
