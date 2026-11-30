# Colonie – RPG médiéval et colonie (NeoForge 1.21.1)

Mod Minecraft Java qui transforme le jeu en RPG médiéval : on commence avec une classe dans un monde
habité, et on peut vivre en aventurier, devenir vassal ou **fonder son propre village** peuplé de PNJ
autonomes.

La vision, les décisions et la feuille de route sont dans [`docs/CONCEPTION.md`](docs/CONCEPTION.md).

## État actuel : phase 3 (IA autonome, économie)

| Fonction | État |
|---|---|
| Code organisé en modules (`core`, `time`, `colony`, `npc`, `ai`, `client`) | ✅ |
| Fichier de config d'équilibrage | ✅ |
| Calendrier du mod (1 mois = 5 jours, 1 an = 12 mois) | ✅ |
| Commandes `/colonie` | ✅ |
| Banc de test serveur + RCON | ✅ |
| Hôtel de ville, 7 ateliers (bûcheron, mineur, fermier, forge, cuisine, caserne, bâtisseur) | ✅ (apparition automatique des colons : provisoire, remplacée en phase 4) |
| PNJ avec identité, âge, personnalité, compétences, bourse | ✅ phase 1 |
| Confiance et souvenirs envers chaque joueur | ✅ phase 1 |
| Fiche du PNJ (écran) | ✅ phase 1 |
| Les monstres s'en prennent aux PNJ, qui fuient | ✅ phase 1 |
| 9 classes, choix au premier lancement, kit de départ | ✅ phase 2 |
| Mana, 4 compétences actives par classe (touches R, G, V, B) | ✅ phase 2 |
| Talents (3 branches × 5 rangs), fiche de personnage (touche K) | ✅ phase 2 |
| Compétences du joueur qui montent à l'usage, avec effet réel | ✅ phase 2 |
| IA utilitaire : les colons décident seuls (besoins, métier, commandes) | ✅ phase 3 |
| Fabrication autonome avec les vraies recettes (établi, coffre, fourneau, outils) | ✅ phase 3 |
| Économie : production privée, taxes, trésor, marché entre colons, grenier | ✅ phase 3 |
| Métiers : bûcheron, mineur, fermier, forgeron, cuisinier, garde | ✅ phase 3 (bâtisseur : phase 5) |
| Faim, repos la nuit, simulation des colonies non chargées | ✅ phase 3 |

### La colonie (phase 3)

Les colons **n'attendent pas d'ordres**. Environ une fois par seconde, chacun note ce qu'il pourrait
faire — manger, se reposer la nuit, ranger, se procurer un outil, travailler, répondre à une commande —
et fait le plus utile. Exemple vécu en test : un bûcheron sans rien abat un arbre à mains nues, fait
des planches, un établi, des bâtons, une hache, puis pose son coffre et y range son bois.

- **Obtenir un objet** : dans son sac → dans son coffre → l'acheter → le fabriquer avec les vraies
  recettes (les ingrédients manquants deviennent des objets à obtenir, l'établi aussi) → sinon passer
  **commande** (le forgeron fabrique les outils commandés). Les outils s'usent et cassent.
- **Économie** : chacun possède sa production et ses pièces. En rangeant, une part (**impôts**,
  10 % par défaut) part à l'**hôtel de ville**, qui est le stock du seigneur. Les autres achètent ce
  dont ils ont besoin dans les coffres des producteurs ; acheter à l'hôtel de ville remplit le
  **trésor**. Qui ne peut pas payer reçoit un peu d'aide du grenier. Sans coffre, un colon vend sa
  production à l'hôtel de ville. Il y a donc des riches et des pauvres.
- **Ateliers** : un colon travaille sans atelier, mais **deux fois plus efficacement** avec.
- **Métiers** :
  - bûcheron : abat, replante les pousses ;
  - mineur : tunnels, dégage les éboulements, ne vise que les minerais que sa pioche peut récolter ;
  - fermier : choisit et laboure son champ (de préférence près de l'eau), sème, récolte ;
  - forgeron : vrai fourneau, fond le minerai, fabrique les outils commandés ;
  - cuisinier : achète le blé et fait du pain ;
  - garde : patrouille, combat les monstres, chasse quand la colonie a faim.
- **Métier attribué** automatiquement (atelier libre, sinon selon les compétences), ou choisi par le
  seigneur sur la fiche du colon.
- **Colonie non chargée** : la production est estimée chaque minute et rangée au retour du colon.

Commandes : `/colonie colonie` (état, trésor, commandes), `/colonie habitants` (ce que fait chacun),
`/colonie impots <0-50>` (seigneur), `/colonie metier <colon> <métier>` (op).

**Limites connues** : le démarrage d'une colonie est dur sans provisions (le blé met du temps à
pousser) — le seigneur doit approvisionner l'hôtel de ville au début ; les grandes forêts de jungle
gênent les déplacements (les colons ne marchent plus sur les feuillages, et se replacent s'ils sont
coincés).

### Classes et compétences du joueur

À la première connexion, un écran propose les **9 classes** (épéiste, archer, mage, prêtre, voleur,
marchand, forgeron, paysan, barde). Le choix est **définitif** et donne un kit de départ, des
compétences de départ et **4 compétences actives** (touches R, G, V, B, modifiables dans les options),
qui coûtent du mana et ont un temps de recharge. Touche **K** : fiche de personnage.

- **Mana** : 20 + bonus de classe + 2 par niveau de Magie ; régénération selon la Magie.
- **Puissance** des compétences actives : selon la compétence associée (×1 au niveau 1, ×2 au niveau 100) et les talents.
- **Talents** : 1 point tous les 5 niveaux de compétence gagnés, à placer dans 3 branches propres à la classe (5 rangs chacune).

| Compétence | Elle monte en… | Effet |
|---|---|---|
| Combat | frappant au corps à corps | +1 % de dégâts au corps à corps par niveau |
| Tir | touchant avec des flèches | +1 % de dégâts à distance par niveau |
| Magie | lançant des compétences de mage | mana max et régénération |
| Soin | soignant | puissance des soins |
| Furtivité | s'approchant accroupi des monstres sans être vu | les monstres vous repèrent plus tard |
| Commerce | commerçant avec les villageois | parfois une émeraude offerte (0,5 %/niveau) |
| Persuasion | gagnant la confiance des PNJ | +1 % de confiance gagnée par niveau |
| Forge | fabriquant outils/armes/armures, fondant des lingots | objets fabriqués plus solides (+0,5 %/niveau) |
| Cuisine | cuisinant | les repas nourrissent plus (+1 %/niveau) |
| Agriculture | récoltant des cultures mûres | chance de double récolte (1 %/niveau) |
| Bûcheronnage | abattant des bûches | coupe plus vite (+1 %/niveau) |
| Minage | minant | mine plus vite, chance de double minerai |
| Construction | posant des blocs | portée de pose/cassage plus longue |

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
| `/colonie joueur <joueur> info` | classe, mana, talents, compétences (op) |
| `/colonie joueur <joueur> classe <classe>` | impose une classe (op ; événement exceptionnel ou test) |
| `/colonie joueur <joueur> reinitialiser` | efface classe, compétences et talents (op) |
| `/colonie joueur <joueur> competence <compétence> <xp>` | ajoute de l'XP (op, test) |
| `/colonie joueur <joueur> lancer <1-4>` / `talent <1-3>` | lance une compétence / dépense un point (op, test) |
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

On oriente le joueur depuis le serveur (`tp Dev x y z <yaw> <pitch>`), après avoir recentré le
pointeur (`input move 640 360`) : sinon la caméra garde un décalage.

## Structure du code (`fr.colonie`)

| Package | Contenu |
|---|---|
| `ColonieMod` | point d'entrée |
| `core/` | `Reg` (enregistrements), `ColonieConfig`, `ColonieCommands`, `ServerEvents` |
| `time/` | `ColonieCalendar` (horloge et dates, sauvegardée avec le monde) |
| `colony/` | `ColonyData` (registre des colonies), `JobType`, blocs hôtel de ville et huttes |
| `skills/` | `Skill`, `SkillSet` : compétences communes joueur/PNJ |
| `player/` | `PlayerClass`, `Ability` + `AbilityEffects` (36 compétences actives), `TalentEffect`, `PlayerProfile` (attaché au joueur), `ProfileService`, `PlayerEvents` (XP et effets des compétences) |
| `npc/` | `ColonistEntity`, `NpcRecord` (fiche), `NpcRegistry` (tous les PNJ, même non chargés), `Personality`, `Relation`, `TrustEvent`, `NpcEvents` |
| `core/network/` | messages réseau (fiche PNJ) |
| `ai/` | `NpcBrain` (cerveau utilitaire), `Action`, `Candidates`, `CraftPlanner` (recettes), `WorkSite` (coffre/établi/fourneau, marché), `ColonistNavigation`, `actions/` (obtenir, ranger, manger, se reposer, couper, miner, cultiver, fondre, patrouiller, chasser, ramasser, replanter) |
| `colony/` (suite) | `Economy` (prix, taxes), `ColonySimulation` (hors chargement), `ColonyCommands` |
| `client/` | rendu, `NpcInfoScreen`, `ClassChoiceScreen`, `CharacterScreen`, `AbilityHud`, touches |
