# Colonie – RPG médiéval et colonie (NeoForge 1.21.1)

Mod Minecraft Java qui transforme le jeu en RPG médiéval : on commence avec une classe dans un monde
habité, et on peut vivre en aventurier, devenir vassal ou **fonder son propre village** peuplé de PNJ
autonomes.

La vision, les décisions et la feuille de route sont dans [`docs/CONCEPTION.md`](docs/CONCEPTION.md).

## État actuel : phase 1 (PNJ « personnes »)

| Fonction | État |
|---|---|
| Code organisé en modules (`core`, `time`, `colony`, `npc`, `ai`, `client`) | ✅ |
| Fichier de config d'équilibrage | ✅ |
| Calendrier du mod (1 mois = 5 jours, 1 an = 12 mois) | ✅ |
| Commandes `/colonie` | ✅ |
| Banc de test serveur + RCON | ✅ |
| Colonie du prototype (hôtel de ville, huttes bûcheron/mineur/fermier) | ✅ provisoire, sera remplacée phases 3 à 5 |
| PNJ avec identité, âge, personnalité, compétences, bourse | ✅ phase 1 |
| Confiance et souvenirs envers chaque joueur | ✅ phase 1 |
| Fiche du PNJ (écran) | ✅ phase 1 |
| Les monstres s'en prennent aux PNJ, qui fuient | ✅ phase 1 |

### Les PNJ

Chaque PNJ a un nom, un âge, une **personnalité** (ce qui compte le plus pour lui, 2 familles d'objets
qu'il aime, 1 qu'il déteste), 13 **compétences** qui montent à l'usage, et une **confiance** envers
chaque joueur, avec les souvenirs qui l'expliquent.

| Action du joueur | Effet sur la confiance |
|---|---|
| Clic droit | ouvre sa fiche ; discuter rapporte un peu, une fois par jour |
| Accroupi + clic droit avec un objet | offre l'objet : apprécié (+10), neutre (+3), détesté (−6) ; les cadeaux répétés le même jour rapportent de moins en moins |
| Offrir de l'or ou des émeraudes | va dans sa bourse ; plaît surtout à ceux qui aiment l'argent |
| Tuer un monstre qui l'attaquait / près de lui | +12 / +3 (plus si la sécurité compte pour lui) |
| Le frapper | −25, et −8 pour chaque PNJ témoin |

Les valeurs sont modulées par ce qui compte pour le PNJ. Paliers : Hostile, Méfiant, Neutre, Amical,
Confiant, Ami (60 : il faudra l'atteindre pour recruter), Allié (85).

Un colon qui travaille progresse dans la compétence de son métier et travaille plus vite en progressant
(×2 au niveau 50, ×3 au niveau 100).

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
| `/colonie pnjs` | nombre de PNJ vivants, partis, morts (op) |
| `/colonie pnj <cible> info [joueur]` | fiche du PNJ dans le chat (op) |
| `/colonie pnj <cible> confiance <joueur> <événement>` | applique un événement de confiance (op, test) |
| `/colonie pnj <cible> competence <compétence> <xp>` | ajoute de l'XP (op, test) |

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

Client réel dans un écran virtuel (Xvfb, rendu logiciel), qui rejoint le serveur de test :

```
tools/test_client.sh start              # lance le client (FR), attend la connexion (joueur « Dev »)
tools/test_client.sh input click 3      # clic droit ; aussi : key Escape, down Shift_L, type …
tools/test_client.sh shot capture.png   # capture d'écran
tools/test_client.sh stop
```

On oriente le joueur depuis le serveur (`tp Dev x y z <yaw> <pitch>`), pas en bougeant la souris.

## Structure du code (`fr.colonie`)

| Package | Contenu |
|---|---|
| `ColonieMod` | point d'entrée |
| `core/` | `Reg` (enregistrements), `ColonieConfig`, `ColonieCommands`, `ServerEvents` |
| `time/` | `ColonieCalendar` (horloge et dates, sauvegardée avec le monde) |
| `colony/` | `ColonyData` (registre des colonies), `JobType`, blocs hôtel de ville et huttes |
| `skills/` | `Skill`, `SkillSet` : compétences communes joueur/PNJ |
| `npc/` | `ColonistEntity`, `NpcRecord` (fiche), `NpcRegistry` (tous les PNJ, même non chargés), `Personality`, `Relation`, `TrustEvent`, `NpcEvents` |
| `core/network/` | messages réseau (fiche PNJ) |
| `ai/` | `WorkGoal` (IA du prototype, remplacée par l'utility AI en phase 3) |
| `client/` | rendu, `NpcInfoScreen` |
