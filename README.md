# Colonie – RPG médiéval et colonie (NeoForge 1.21.1)

Mod Minecraft Java qui transforme le jeu en RPG médiéval : on commence avec une classe dans un monde
habité, et on peut vivre en aventurier, devenir vassal ou **fonder son propre village** peuplé de PNJ
autonomes.

La vision, les décisions et la feuille de route sont dans [`docs/CONCEPTION.md`](docs/CONCEPTION.md).

## État actuel : phase 0 (fondations)

| Fonction | État |
|---|---|
| Code organisé en modules (`core`, `time`, `colony`, `npc`, `ai`, `client`) | ✅ |
| Fichier de config d'équilibrage | ✅ |
| Calendrier du mod (1 mois = 5 jours, 1 an = 12 mois) | ✅ |
| Commandes `/colonie` | ✅ |
| Banc de test serveur + RCON | ✅ |
| Colonie du prototype (hôtel de ville, huttes bûcheron/mineur/fermier) | ✅ provisoire, sera remplacée phases 3 à 5 |

### Jouer avec le prototype actuel

1. **Hôtel de ville** (`BBB / BCB / PPP` : briques, coffre, planches) : coffre de la colonie. Il fait encore
   apparaître des colons automatiquement (comportement du prototype, remplacé en phase 4 par le
   recrutement et les naissances).
2. **Huttes** (`PPP / PTP / PPP` : planches + outil en pierre) à moins de 48 blocs : bûcheron, mineur, fermier.
3. Clic droit sur une hutte, un colon ou l'hôtel de ville : infos dans la barre d'action.

### Commandes

| Commande | Rôle |
|---|---|
| `/colonie date` | date du calendrier (jour, mois, an, heure) |
| `/colonie temps avancer <jours>` | avance le temps (op) |
| `/colonie temps avancerTicks <ticks>` | idem, au tick près (op) |
| `/colonie colonies` | liste les colonies du monde (op) |

### Configuration

`config/colonie-server.toml` (créé au premier lancement) :

| Section | Clé | Défaut |
|---|---|---|
| `temps` | `joursParMois` / `moisParAn` | 5 / 12 |
| `population` | `grossesseMinutes` | 20 (1 jour Minecraft) |
| `population` | `ageAdulteMinutes` | 120 (2 h de jeu) |
| `population` | `vieMinMinutes` / `vieMaxMinutes` | 1200 / 1800 (20 h à 30 h) |
| `colonie` | `rayon` / `maxColons` / `membresFondation` | 48 / 100 / 5 |
| `monde` | `tailleCarte` | 2048 blocs |

Le calendrier utilise son propre compteur, qui ne recule jamais. Dormir le fait avancer ; un `/time set`
n'a aucun effet dessus.

## Construire

```
gradle build          # jar dans build/libs/ → à copier dans le dossier mods/ (NeoForge 21.1.x)
gradle runClient      # lancer le jeu de développement
```

Java 21 requis. Les blockstates, modèles, recettes et textures sont générés par `tools/gen_data.py` et
`tools/gen_textures.py`. Les fichiers de langue (`assets/colonie/lang/fr_fr.json`, `en_us.json`) sont
édités à la main.

## Tester (serveur headless)

```
tools/test_server.sh reset                 # monde de test neuf (plat)
tools/test_server.sh start                 # lance le serveur, attend qu'il soit prêt
tools/test_server.sh cmd "colonie date" "tick sprint 2400"
tools/test_server.sh stop                  # sauvegarde et arrête
tools/test_server.sh errors                # exceptions dans les logs ?
```

Le rendu côté client (écrans, modèles, textures) ne peut pas être testé dans le conteneur headless.

## Structure du code (`fr.colonie`)

| Package | Contenu |
|---|---|
| `ColonieMod` | point d'entrée |
| `core/` | `Reg` (enregistrements), `ColonieConfig`, `ColonieCommands`, `ServerEvents` |
| `time/` | `ColonieCalendar` (horloge et dates, sauvegardée avec le monde) |
| `colony/` | `ColonyData` (registre des colonies), `JobType`, blocs hôtel de ville et huttes |
| `npc/` | `ColonistEntity` |
| `ai/` | `WorkGoal` (IA du prototype, remplacée par l'utility AI en phase 3) |
| `client/` | rendu |
