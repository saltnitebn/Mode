# Quêtes et donjons : format des fichiers de données

Les quêtes et les donjons sont des fichiers JSON chargés au démarrage (et rechargés avec `/reload`).
On peut en ajouter ou en remplacer avec un **datapack**, sans toucher au code. En cas d'erreur, le fichier
est ignoré et la raison s'affiche dans les logs (`Quête … ignorée : …`).

| Contenu | Dossier |
|---|---|
| Quêtes | `data/<espace>/colonie_quests/<nom>.json` (sous-dossiers permis) |
| Donjons | `data/<espace>/colonie_dungeons/<nom>.json` |

L'identifiant est tiré du chemin : `data/colonie/colonie_quests/pnj/moisson.json` → `colonie:pnj/moisson`.

## Quête

```json
{
  "title": "La moisson",
  "description": "Les greniers sont bas. Rapportez-moi du blé.",
  "giver": "npc",
  "job": "farmer",
  "min_trust": 0,
  "requires": ["colonie:pnj/autre_quete"],
  "requires_founded": false,
  "repeatable": true,
  "cooldown_days": 3,
  "objectives": [
    { "type": "deliver", "item": "minecraft:wheat", "count": 32 }
  ],
  "rewards": {
    "treasury": 30,
    "items": [{ "item": "minecraft:emerald", "count": 2 }],
    "renown": 3,
    "reputation": 3,
    "trust": 1,
    "xp": { "skill": "farming", "amount": 150 }
  }
}
```

| Champ | Rôle | Défaut |
|---|---|---|
| `title`, `description` | textes affichés | (obligatoire), vide |
| `giver` | `npc` : proposée dans la fiche d'un colon, à lui rendre. `colony` : objectif donné tout seul au seigneur, validé tout seul. `merchant_guild` / `adventurer_guild` : contrat d'une guilde (membres seulement, à rendre à n'importe quel maître de cette guilde). `lord` : quête d'un seigneur à ses vassaux | `npc` |
| `min_rank` | rang de guilde minimal (0 à 3) | 0 |
| `deliver_elsewhere` | le contrat doit être rendu dans une autre ville que celle où il a été pris | `false` |
| `job` | métier du PNJ qui la propose (`lumberjack`, `miner`, `farmer`, `smith`, `cook`, `guard`, `builder`) ; absent = n'importe qui | – |
| `min_trust` | confiance minimale du PNJ envers le joueur (Amical 10, Confiance 30, Ami 60, Allié 85) | 0 |
| `requires` | quêtes à avoir terminées avant | aucune |
| `requires_founded` | la colonie (du donneur, ou du joueur pour `colony`) doit être fondée | `false` |
| `repeatable`, `cooldown_days` | peut être refaite, après tant de jours | `false`, 3 |

### Objectifs

| `type` | Champs | Remarque |
|---|---|---|
| `deliver` | `item` (ou `#tag`, ex. `#minecraft:logs`), `count` | quête de PNJ : pris dans l'inventaire au rendu ; quête de colonie : compté dans le coffre de l'hôtel de ville (sans être retiré) |
| `kill` | `entity` (ou `#tag`), `count` | compté quand le joueur tue la créature |
| `colony` | `stat`, `count` | `population`, `homes` (colons logés), `huts` (ateliers), `cemetery`, `treasury`, `founded`, `renown` |
| `dungeon` | `dungeon` (identifiant d'un modèle) | accepter la quête crée le donjon et donne une boussole ; rempli à la mort du boss |
| `visit` | `site` : `city`, `castle`, `village`, `abbey`, `port`, `mine`, `ruin`, `dungeon` ou `any` | le lieu non découvert le plus proche est choisi (boussole fournie) ; rempli en y entrant |

### Récompenses

`treasury` (pièces au trésor de la colonie du joueur, ou pépites d'or s'il n'en a pas), `items`, `renown`
(renommée de sa colonie), `reputation` (auprès du village du donneur, défaut 3), `trust` (> 0 : le donneur
gagne de la confiance), `xp` (compétence du joueur : `combat`, `archery`, `magic`, `healing`, `stealth`,
`trade`, `persuasion`, `smithing`, `cooking`, `farming`, `woodcutting`, `mining`, `building`), `guild_points`
(points de la guilde qui donne le contrat ; les pièces sont majorées de 15 % par rang).

Un même PNJ propose au plus **2 quêtes nouvelles** à la fois, tirées parmi celles qu'il peut donner ;
le tirage change chaque semaine du calendrier.

## Donjon

```json
{
  "name": "La Crypte oubliée",
  "rooms": 4,
  "wall": "minecraft:stone_bricks",
  "wall_alt": "minecraft:cracked_stone_bricks",
  "floor": "minecraft:polished_andesite",
  "light": "minecraft:soul_lantern",
  "mobs": ["minecraft:zombie", "minecraft:skeleton"],
  "boss": {
    "entity": "minecraft:wither_skeleton",
    "name": "Le Roi-Squelette",
    "health": 160, "damage": 9, "armor": 8, "speed": 0.27,
    "weapon": "minecraft:stone_sword",
    "minions": "minecraft:skeleton", "minion_count": 4
  },
  "loot": "minecraft:chests/simple_dungeon",
  "boss_loot": "minecraft:chests/desert_pyramid",
  "depth": 16,
  "distance": [150, 350],
  "renown": 50
}
```

- `rooms` : nombre de salles, salle du boss comprise ; `depth` : profondeur de l'escalier (réduite si le sol est trop bas).
- `mobs` : un générateur de monstres par salle (hors salle du boss) ; `loot` : coffres des salles ; `boss_loot` : coffre qui apparaît à la mort du boss.
- `boss.entity` : n'importe quelle créature du jeu. Il porte une couronne (casque en or), apparaît quand un joueur entre dans sa salle, appelle `minion_count` × `minions` à mi-vie et enrage au quart.
- `distance` : distance (en blocs) entre le donneur de la quête et le donjon ; `renown` : renommée gagnée par la colonie de chaque vainqueur.
