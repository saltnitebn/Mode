# Colonie – RPG médiéval et colonie (Forge 1.21.1)

Mod Minecraft Java qui transforme le jeu en RPG médiéval : on commence avec une classe dans un monde
habité, et on peut vivre en aventurier, devenir vassal ou **fonder son propre village** peuplé de PNJ
autonomes.

La vision, les décisions et la feuille de route sont dans [`docs/CONCEPTION.md`](docs/CONCEPTION.md).

## État actuel : phases 0 à 8 terminées (Forge 1.21.1, interfaces médiévales, skins variés)

| Fonction | État |
|---|---|
| Code organisé en modules (`core`, `time`, `colony`, `npc`, `ai`, `client`) | ✅ |
| Fichier de config d'équilibrage | ✅ |
| Calendrier du mod (1 mois = 5 jours, 1 an = 12 mois) | ✅ |
| Commandes `/colonie` | ✅ |
| Banc de test serveur + RCON | ✅ |
| Hôtel de ville, 7 ateliers (bûcheron, mineur, fermier, forge, cuisine, caserne, bâtisseur), cimetière | ✅ |
| PNJ avec identité, âge, personnalité, compétences, bourse | ✅ phase 1 |
| Confiance et souvenirs envers chaque joueur | ✅ phase 1 |
| Fiche du PNJ (écran) | ✅ phase 1 |
| Les monstres s'en prennent aux PNJ, qui fuient | ✅ phase 1 |
| 8 classes, choix au premier lancement, kit de départ | ✅ phase 2 |
| Mana, 4 compétences actives par classe (touches R, G, V, B) | ✅ phase 2 |
| Talents (3 branches × 5 rangs), fiche de personnage (touche K) | ✅ phase 2 |
| Compétences du joueur qui montent à l'usage, avec effet réel | ✅ phase 2 |
| IA utilitaire : les colons décident seuls (besoins, métier, commandes) | ✅ phase 3 |
| Fabrication autonome avec les vraies recettes (établi, coffre, fourneau, outils) | ✅ phase 3 |
| Économie : production privée, taxes, trésor, marché entre colons, grenier | ✅ phase 3 |
| Métiers : bûcheron, mineur, fermier, forgeron, cuisinier, garde | ✅ phase 3 (bâtisseur : phase 5) |
| Faim, repos la nuit, simulation des colonies non chargées | ✅ phase 3 |
| Logements (lits), sans-abri, classes sociales | ✅ phase 4 |
| Couples par affinité, grossesse, naissances, enfants qui grandissent | ✅ phase 4 |
| Vieillesse, « à terre » avant la mort, cimetière et tombes | ✅ phase 4 |
| Arrivées rares selon l'attrait de la colonie (plus d'apparition automatique) | ✅ phase 4 |
| Camp puis fondation (5 personnes dont un bâtisseur, provisions) | ✅ phase 7 |
| Recrutement (villageois du jeu de base, colons d'autres colonies) | ✅ phase 7 |
| Quêtes en fichiers de données, offertes par les PNJ ; journal (touche J) | ✅ phase 7 |
| Objectifs de colonie enchaînés après la fondation | ✅ phase 7 |
| Donjons générés avec boss (barre de vie, renforts, rage), boussole | ✅ phase 7 |
| Renommée, titres et anoblissement (Chevalier → Duc) | ✅ phase 7 |
| Réputation par village, noms de lieux générés | ✅ phase 7 |
| Bâtisseur : ordres (genre, nombre, placement), chantiers bloc par bloc avec les vrais matériaux | ✅ phase 5 |
| Ateliers améliorables (niveaux 2 et 3 : ouvrier plus efficace) | ✅ phase 5 |
| Type de monde « Colonie » (bordure 2 048 blocs), départ près d'un village | ✅ phase 6 |
| 30 lieux générés : villes, châteaux, villages, abbayes, ports, mines, ruines, donjons | ✅ phase 6 |
| Bâtiments par plans paramétrés (16 genres, variantes, matériaux selon le biome) | ✅ phase 6 |
| Lieux peuplés de PNJ (même IA), rôles : prévôt, seigneur, abbé, maîtres de guilde | ✅ phase 6 |
| Guildes marchande et des aventuriers (rangs, contrats, missions, caravanes, recrutement) | ✅ phase 6 |
| Vassalité : serment, tribut, quêtes du seigneur, adoubement, baronnie, villages protégés | ✅ phase 6 |
| Version Forge 1.21.1 (TLauncher), sans mixin | ✅ phase 8 |
| Interfaces médiévales (parchemin, bois, rubans, onglets, portrait) | ✅ phase 8 |
| Skins des PNJ dessinés selon métier, rôle, climat d'origine, âge et sexe | ✅ phase 8 |

### La population (phase 4)

- **Logement** : chaque lit dans la colonie loge un colon (il le réclame et y dort la nuit). Sans lit,
  il est **sans-abri** et dort près de l'hôtel de ville. Avoir des lits ne fait pas venir les gens.
- **Classes sociales** selon la bourse : pauvre, modeste, aisé, riche.
- **Couples** : les adultes qui passent du temps ensemble gagnent de l'affinité, selon la
  compatibilité de leurs personnalités ; au-delà d'un seuil (config), ils forment un couple — sans
  l'accord du joueur.
- **Naissances** : une femme en couple, logée et nourrie peut attendre un enfant (chance par jour,
  config). Grossesse : **20 minutes**. L'enfant porte le nom de son père, hérite un peu de la
  personnalité et des talents de ses parents, naît petit et grandit (taille réelle) ; il ne travaille
  pas. **Adulte en 2 heures** de jeu, il choisit alors un métier.
- **Vieillesse** : mort naturelle entre 20 h et 30 h de jeu (config) ; les anciens travaillent moins vite.
- **À terre** : un coup mortel fait tomber le colon ; pendant 60 s (config), un soin du prêtre ou une
  pomme dorée (clic droit) le relève — sinon il meurt de ses blessures.
- **Cimetière** (`colonie:cemetery`, croix de pierre) : les morts y sont enterrés en rangées, avec une
  **pierre tombale** (clic droit : nom, âge, métier, cause, jour). Sans cimetière, les morts non
  enterrés rendent la colonie moins attirante.
- **Arrivées** : une fois par jour, un voyageur peut s'installer, avec une chance faible multipliée
  par l'**attrait** de la colonie (nourriture en réserve, gardes, lits libres ; moins avec des
  sans-abri, des morts non enterrés, des impôts lourds). Le recrutement viendra en phase 7.

Commandes de test (op) : `/colonie population arrivee | attrait | couple <a> <b> | vieillir <colon> <minutes> | blesser <colon>`.

### Fondation : du camp à la colonie

Poser un hôtel de ville crée d'abord un **camp** : des voyageurs peuvent s'y installer, mais il n'y a
ni impôts ni naissances. Pour **fonder** la colonie (accroupi + clic sur l'hôtel de ville, ou
`/colonie fonder`), il faut réunir **5 personnes** (le seigneur compte, pas les enfants), dont **un
bâtisseur**, et **120 points de nourriture** dans l'hôtel de ville (un pain = 5). Un clic normal sur
l'hôtel de ville ouvre son menu, qui liste ce qui manque. Les colonies des anciennes sauvegardes sont déjà fondées.

### Recrutement

**Accroupi + clic main vide** sur un PNJ qui n'est pas de votre colonie pour lui proposer de vous rejoindre
(il faut posséder un hôtel de ville, camp ou colonie) :
- **villageois du jeu de base** : il faut une **réputation de 20** auprès de lui (`reputationRecrutement`),
  qu'on gagne surtout en commerçant (une dizaine d'échanges) ou en guérissant un zombie. Son métier est repris :
  maçon → **bâtisseur**, fermier → fermier, boucher → cuisinier, forgerons → forgeron ;
- **colon d'une autre colonie** : il faut sa confiance au niveau **« Ami »**.

La recrue part s'installer à votre hôtel de ville.

### Le bâtisseur (phase 5)

Après la fondation, le bâtisseur reçoit ses **ordres de départ** : sa cabane, puis des maisons jusqu'à ce que tout le
monde soit logé, puis les ateliers des métiers des fondateurs. Le seigneur gère les ordres depuis la **fiche du
bâtisseur** (bouton « Ordres de construction ») ou par `/colonie chantier` :

- **Genre** : maison, maison du seigneur (ses lits ne sont pas pris par les colons), atelier d'un métier, champ,
  puits, cimetière, église, taverne, étal, caserne, ou **amélioration** des ateliers d'un métier (niveau 2 ou 3).
- **Nombre** : 1 à 20, ou « auto » pour les maisons (jusqu'à ce que tout le monde soit logé).
- **Placement** : **quadrillage** autour de l'hôtel de ville, **le long d'une route** (à côté des chemins existants),
  ou **au hasard**. Le bâtisseur choisit seul l'emplacement (terrain plat, rien de construit dessus) et la variante ;
  s'il ne trouve pas de place, il réessaie le lendemain.
- Les ordres se traitent dans l'ordre de la liste (boutons ▲ et ✕) ; « Abandonner le chantier » laisse le bâtiment
  en l'état et passe au suivant.

**Le chantier** progresse **bloc par bloc** : dégagement, fondations, murs, toit, puis portes, lits et décorations.
Le bâtisseur consomme les **vrais matériaux**, qu'il prend dans son coffre ou dans l'**hôtel de ville**. N'importe
quel bois convient (bûches, planches, escaliers, dalles, barrières, portes), et n'importe quelle couleur pour les
lits et la laine. S'il manque quelque chose, il le **fabrique** avec les vraies recettes (planches, escaliers, établi,
cabane d'atelier…), l'achète au marché de la colonie, ou le **commande** : le seigneur reçoit un message (au plus un
toutes les 2 minutes par matériau), et en attendant il avance ce qu'il peut ailleurs sur le chantier. Les vitres,
lanternes et objets décoratifs sont facultatifs : sans eux, la case reste vide. Après chaque bâtiment, il trace un
**chemin de terre battue** de la porte vers l'hôtel de ville.

**Améliorer un atelier** coûte 24 pierres et 6 lingots de fer (niveau 2), puis 48 pierres, 16 fers et 4 ors
(niveau 3). Chaque niveau rend son ouvrier 25 % plus efficace.

### La Guilde des bâtisseurs (décembre 2026)

Les villes s'agrandissent par des **projets commandés et payés** : par le joueur, maire de sa colonie, et par les chefs
des villes de PNJ (maire, seigneur, roi). Rien ne se crée : le prix vient du trésor, les matériaux de vraies réserves.

**1. Les commandes** (`construction/ProjectOrder`, sauvegardées avec la ville) : type de bâtiment, niveau 1 à 3,
emplacement et rotation, commanditaire (joueur, maire, seigneur ou roi), prix, statut (en attente, payé, en chantier,
terminé, annulé) et avancement en %. **3 commandes actives au plus** par ville. Le prix est **débité du trésor** au
moment de la commande, gardé sur la commande et **versé au bâtisseur au fil des blocs posés** (le reste à la fin) ;
une commande annulée rend au trésor ce qui n'a pas encore été versé. Le message de fin dit qui a bâti et **qui a payé**.
**Plusieurs bâtisseurs** dans la ville : un seul pose les blocs (le chef de chantier), les autres l'aident sur place,
et le chantier va **50 % plus vite par bâtisseur de plus**.

**2. La Table des plans** : **clic droit sur la hutte du bâtisseur**. Pour chaque bâtiment : nom, aperçu (emprise,
hauteur, nombre de blocs), **prix** (une pièce par bloc, comme les réparations, ×1,5 au niveau 2, ×2 au niveau 3),
**matériaux**, **durée** estimée, **effet en jeu**, **rang requis**. « Commander » est grisé si le trésor ne suffit
pas, si le rang est trop bas ou si la file est pleine (la raison s'affiche au survol).
- **Village (maire)** : maison, refuge, champ, puits, ateliers, étal, cimetière.
- **Bourg (seigneur)** : forge, taverne, caserne, église, maison du seigneur.
- **Cité (roi)** : remparts, tour de garde, cathédrale, port.
- Chaque bâtiment a **3 niveaux** : niveau 1 en bois et pavés ; niveau 2 avec la pierre taillée de la ville ; niveau 3
  avec toutes les décorations (elles ne sont plus facultatives). Les niveaux 2 et 3 rendent la ville plus attirante.
  **Améliorer = commander le niveau suivant** : le bâtisseur rebâtit sur place un bâtiment de la Guilde du niveau
  précédent (ce qu'il démonte va au grenier). Pour un **atelier** ou la **forge**, le niveau suivant est l'amélioration
  d'atelier déjà connue (outillage, ouvrier plus efficace).

**3. Le parchemin de chantier** (colonie du joueur) : après une commande, vous recevez un **Parchemin de chantier**.
Clic droit : le bâtiment apparaît en **hologramme** semi-transparent là où vous regardez (jusqu'à 64 blocs) ;
**Maj + molette** le tourne d'un quart de tour ; **clic droit** valide l'emplacement. L'hologramme est **rouge** si
l'emplacement ne va pas (trop loin de l'hôtel de ville, sur un bâtiment ou un autre chantier, terrain trop inégal) ; le
serveur revérifie tout. Un parchemin perdu se refait depuis la Table des plans. Le **rang de votre colonie** suit votre
noblesse : village au départ, **bourg quand vous êtes baron** (ou plus) ; la cité reste réservée à Unterlinden.

**4. Les requêtes des habitants** (colonie du joueur) : chaque jour, les habitants affichent leurs besoins au
**menu de l'hôtel de ville** (**clic droit**, voir « Le menu de l'hôtel de ville ») : une famille sans maison ou un bébé né → une
maison ; le refuge plein → un refuge ; un ouvrier plus doué que son atelier (10 niveaux de métier par niveau
d'atelier) → l'amélioration ; moins d'un garde pour 8 habitants et pas de caserne → une caserne (si le rang le
permet). **Accepter** = commande + paiement, et **+5 de confiance** du demandeur ; **refuser** = **−3**. Une requête
non traitée disparaît au bout de 5 jours.

**Le menu de l'hôtel de ville** (**clic droit sur l'hôtel de ville**) rassemble toutes les requêtes, qui ne passent plus
par le chat : matériaux qui manquent au chantier ou aux réparations, outils que personne ne peut vendre ni fabriquer,
bâtiments demandés, ordres sans emplacement, rêves qui attendent le seigneur ; pour un camp, ce qu'il manque pour
fonder. **Donner** prend dans l'inventaire ce qu'il faut (jamais un objet enchanté ou renommé) et le range au grenier, où
l'habitant vient se servir. En bas : le **grenier** (ou **accroupi + clic droit, mains vides**) et la Table des plans. Une nouvelle
requête affiche seulement un court rappel au-dessus de la barre d'objets, une fois par minute au plus.

**5. Les chefs des villes de PNJ** : chaque mois (5 jours), le chef de chaque ville (le roi, sinon le seigneur, sinon le
maire) examine les besoins avec les mêmes règles, **commande le plus urgent s'il a le trésor**, et choisit seul
l'emplacement : parmi les terrains libres (ni route ni bâtiment dessous), **le plus plat**, puis **le plus proche du
centre**. Branché sur le maire qui affecte les métiers (`TownLife`). La file appartient à la ville : **à la mort d'un
chef, son successeur la reprend** (annoncé aux joueurs présents). Une ville sans bâtisseur en nomme un.

**6. La construction** : le bâtisseur construit **couche par couche, de bas en haut**, **environ un bloc par seconde**,
**de 7 h à 18 h** et **pas sous l'orage**. Ses matériaux suivent **exactement la chaîne des réparations** : son coffre
et le grenier de l'hôtel de ville, puis les **débris** tombés autour du chantier, puis l'**achat à l'échoppe** sur le
trésor ; sinon il le **fabrique** ou l'**achète à un habitant**. S'il manque encore quelque chose, une **bulle** au-dessus
de sa tête dit « Il me manque 12 Pierre », le **chantier se met en pause** (affiché sur le panneau et dans la Table des
plans), et il reprend dès que le matériau arrive.

**7. Le chantier vivant** : au démarrage, une **palissade** de barrières entoure l'emprise (entrée devant la porte) et
un **panneau** « Chantier – Maison – niv. 1 – 42 % » se met à jour en direct. Des **échafaudages** montent aux quatre
angles avec le bâtiment. **Sons de marteau et poussière** à chaque bloc. Les **habitants qui passent** s'arrêtent 3 à 5
secondes pour regarder. À la fin, **inauguration** : la cloche sonne, des **feux d'artifice** partent, un message dans
le chat, **+5 de confiance** de tous les habitants (envers vous dans votre colonie, envers les joueurs présents dans
une ville de PNJ) ; la palissade, le panneau et les échafaudages disparaissent.

**Choix faits faute de précision** (l'option la plus simple) :
- Barrières, panneau et échafaudages **ne se créent pas** : le bâtisseur les prend sur lui, dans son coffre ou au grenier,
  et les y rend à la fin. Avant d'ouvrir un chantier, il fabrique ou achète des barrières et un panneau ; les
  **échafaudages** ne sont posés que s'il y en a au grenier. Sans matériel, le chantier se fait sans (message).
- Les **feux d'artifice** sont ceux du grenier (3 au plus) ; s'il n'y en a pas, ce sont des étincelles (simple effet visuel).
- L'**aperçu** du catalogue est l'icône du bâtiment avec son emprise et son nombre de blocs (pas de rendu 3D) ; le
  vrai bâtiment se voit en hologramme avec le parchemin.
- Le **prix** est la main-d'œuvre (une pièce par bloc) ; les matériaux achetés à l'échoppe sont payés en plus par le trésor.
- « **Pluie forte** » = orage. « **Baron avec un fief** » = titre de baron ou plus (votre colonie est votre fief).
- La **file** est par ville : 3 commandes actives (en attente, payées ou en chantier). Les commandes de la Guilde passent
  avant les ordres classiques du bâtisseur, qui existent toujours (fiche du bâtisseur).
- Le **port** se pose sur l'eau (le seul bâtiment qui l'accepte).
- Un **ouvrier plus doué que son atelier** : sa compétence de métier atteint 10 × le niveau de l'atelier.

Code : `construction/Guild` (catalogue, rang, prix, file, requêtes, chefs PNJ), `ProjectOrder`, `SiteScrollItem`
(parchemin), `SiteLife` (palissade, panneau, échafaudages, passants, inauguration), `WatchSiteAction`, `BuildAction`
(chantier de la Guilde), `client/GuildPlansScreen` (Table des plans et tableau des requêtes), `client/Hologram`.

### Le monde Colonie (phase 6)

Créer un monde avec le type **« Colonie »** (bouton « Type de monde »). La carte fait **2 048 blocs** de côté
(bordure, réglable avec `tailleCarte`) et contient une trentaine de lieux prévus dès la création :

| Lieu | Nombre (carte de 2 048) | Contenu |
|---|---|---|
| Ville | 2 | grande place avec puits et étals, hôtel de ville, église, taverne, **guilde marchande**, **guilde des aventuriers**, tous les ateliers, caserne, 14 à 20 maisons, cimetière, champs |
| Château | 3 | courtines, tours, porte fortifiée, donjon (salle du trône, chambre du seigneur), caserne, forge, puits ; un hameau le long de la route |
| Village | 8 | place et puits, hôtel de ville, ateliers, maisons, parfois chapelle ou taverne, cimetière, champs |
| Abbaye | 2 | abbatiale avec clocher, cloître, dortoir des moines, cuisine, champs, cimetière |
| Port | 2 | village côtier avec quai sur la mer |
| Mine | 2 | entrée de mine qui descend sous terre, ateliers de mineurs et de forgeron |
| Ruines | 7 | bâtiments effondrés, coffre, parfois un générateur de monstres |
| Donjon | 4 | un des donjons à boss de la phase 7 |

- Un lieu est **construit quand un joueur approche** (à 128 blocs de son bord), en quelques secondes, sans bloquer
  le jeu. Les matériaux suivent le biome (chêne, sapin, bouleau, acacia, jungle, grès du désert…).
- Le joueur **commence près d'un village**. En entrant dans un lieu, son nom s'affiche à l'écran
  (« Château de Rougebois — Château – Comtesse ») ; `/colonie lieux` liste les lieux découverts.
- Les lieux habités sont des **colonies de PNJ** : mêmes colons, même IA (métiers, couples, naissances).
  Leurs blocs essentiels sont incassables ; abîmer un village fait baisser votre réputation.
- **Rôles** : prévôt (village), bourgmestre (ville), seigneur (château, avec un titre : Baron, Vicomte, Comte),
  abbé, maîtres de guilde. Un PNJ à rôle ne peut pas être recruté.
- Les villages, ports et mines proches d'un château sont **son domaine** ; quelques-uns restent libres.

### Guildes (phase 6)

Une guilde est une seule organisation avec une maison dans chaque ville. Parler à son maître :

- **Adhérer** : 5 émeraudes. Les contrats ou missions rapportent des **points de guilde** ; les points donnent un
  **rang** (10, 30, 60 points). Plus de propositions et de meilleures récompenses avec le rang.
- **Guilde marchande** (Colporteur → Marchand → Négociant → Maître négociant) : contrats de livraison (certains à
  livrer dans **une autre ville**), ouverture de routes commerciales, et **caravanes** : voyage immédiat vers un lieu
  déjà découvert, payé en émeraudes (moins cher avec le rang).
- **Guilde des aventuriers** (Bronze → Argent → Or → Platine) : contrats de chasse, exploration de ruines ou de lieux
  inconnus, missions de donjon, et **recrutement d'un aventurier** (rang Argent, confiance du maître « Ami »,
  10 émeraudes) qui rejoint votre colonie comme garde aguerri.

### Vassalité (phase 6)

- **Prêter serment** à un seigneur de château (sa confiance doit être au moins « Confiance », votre colonie fondée) :
  votre colonie devient vassale, verse chaque jour un **tribut** (5 % du trésor), et le seigneur vous confie
  ses **quêtes** (ost, ravitaillement, inspection, donjon du domaine…).
- **Adoubement** : confiance « Ami » et 3 quêtes du seigneur → vous êtes fait **Chevalier**. **Baronnie** : confiance
  « Allié », 8 quêtes et 10 habitants → **Baron**. Ces titres s'ajoutent à ceux gagnés par la renommée.
- **Rompre le serment** est possible, au prix de la confiance du seigneur et de la réputation dans son domaine.
- Devenu **Baron**, vous pouvez prendre sous votre protection un **village libre** où votre réputation atteint 50
  (en parlant à son prévôt) : il vous verse tribut et fait votre renommée.

### Quêtes (phase 7)

- **Quêtes de PNJ** : la fiche d'un colon (clic droit) propose jusqu'à **2 quêtes**, selon son **métier** et
  votre **confiance** (elles changent chaque semaine). Survolez le bouton pour voir objectifs et récompenses.
  Une fois les objectifs remplis, revenez le voir : bouton **« Rendre »**.
- **Objectifs** : livrer des objets, vaincre des créatures, purger un donjon, atteindre un état de la colonie.
- **Récompenses** : pièces (au trésor de votre colonie), objets, renommée, XP de compétence, confiance du
  donneur, réputation auprès de son village.
- **Objectifs de colonie** : donnés tout seuls au seigneur (« Fonder la colonie », puis « Un toit pour
  chacun », « Le dernier repos », « Les premiers ateliers », « Le grenier plein », « Un vrai bourg »…),
  validés automatiquement.
- **Journal** : touche **J** (ou `/colonie quetes`).
- 26 quêtes fournies dans `data/colonie/colonie_quests/` ; le format est décrit dans
  [`docs/QUETES.md`](docs/QUETES.md). On peut en ajouter avec un datapack, sans toucher au code.

### Donjons (phase 7)

Une quête de donjon crée le donjon à 150–700 blocs et donne une **boussole** qui y mène. Une entrée en ruine,
un escalier, des salles (générateurs de monstres, coffres) reliées par des couloirs, puis la **salle du boss** :
il apparaît quand on y entre, avec une barre de vie. À mi-vie il appelle des renforts, au quart il enrage ;
s'il n'y a plus personne pendant une minute, il se soigne. Vaincu : coffre de trésor, renommée, objectif rempli.
4 donjons : la Crypte oubliée, le Repaire des araignées, la Mine maudite, le Tombeau du chevalier.

### Renommée et titres (phase 7)

La **renommée** de la colonie monte avec les quêtes, les donjons, la fondation et chaque jour selon la taille.
Personne ne naît noble : le seigneur est **anobli** quand sa colonie est assez renommée et peuplée.

| Titre | Renommée | Habitants |
|---|---|---|
| Chef de camp / Seigneur | – (avant / après fondation) | – |
| Chevalier | 100 | 8 |
| Baron | 300 | 15 |
| Vicomte | 600 | 22 |
| Comte | 1 000 | 30 |
| Marquis | 1 800 | 45 |
| Duc | 3 000 | 60 |

Le titre précède le nom du joueur dans le chat et la liste des joueurs. Chaque lieu reçoit un **nom généré**
(Guébois, Rochefort, Saint-Aubin…), modifiable par le seigneur (`/colonie nommer`). Votre **réputation** auprès
d'un autre village monte avec les quêtes de ses habitants (`/colonie reputation`).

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

À la première connexion, un écran propose les **8 classes** (épéiste, archer, mage, prêtre, voleur,
marchand, forgeron, paysan). Le choix est **définitif** et donne un kit de départ, des
compétences de départ et **4 compétences actives** (touches R, G, V, B, modifiables dans les options),
qui coûtent du mana et ont un temps de recharge. Touche **K** : fiche de personnage.

- **Mana** : 20 + bonus de classe + 2 par niveau de Magie ; régénération selon la Magie.
- **Puissance** des compétences actives : selon la compétence associée (×1 au niveau 1, ×2 au niveau 100) et les talents.
- **Talents** : 1 point tous les 5 niveaux de compétence gagnés, à placer dans 3 branches propres à la classe (5 rangs chacune).
- **Brigand** : ce n'est pas une classe, c'est une réputation (`player/Outlaw.java`). Un vol (vol à la tire,
  caravane arrêtée) fait de vous un *petit brigand* (larcin, −5 par jour) ; laisser mourir un innocent qu'on a
  mis à terre fait de vous un *brigand, hors-la-loi* (sang, −1 par jour). Les bonnes actions (bandit tué,
  escorte menée à bien, quête rendue) effacent plus vite. Brigand : les clans de bandits vous laissent passer ;
  hors-la-loi : les gardes des villes des PNJ vous attaquent à vue. « Halte-là ! » : accroupi, épée ou hache en
  main, clic droit sur un marchand ambulant.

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
| `/colonie fonder` | fonde la colonie la plus proche si les conditions sont réunies |
| `/colonie nommer <nom>` | renomme sa colonie |
| `/colonie renommee` | titre, renommée et titres suivants |
| `/colonie reputation` | votre réputation auprès des autres villages |
| `/colonie quetes` | journal de quêtes dans le chat |
| `/colonie quete abandonner <id>` | abandonne une quête de PNJ |
| `/colonie quete liste` / `donner <id> <pnj>` / `terminer <id>` | quêtes chargées / donner / terminer (op, test) |
| `/colonie donjon creer <modèle>` / `liste` | crée un donjon devant soi / liste les donjons (op) |
| `/colonie renommee ajouter <points>` | ajoute de la renommée (op, test) |
| `/colonie chantier` | état du chantier et ordres du bâtisseur |
| `/colonie chantier ajouter <genre> [métier] <nombre> [placement]` | ajoute un ordre (`house`, `manor`, `workshop`, `farm`, `well`, `cemetery`, `church`, `tavern`, `stall`, `barracks`, `upgrade` ; `grid`, `road`, `random`) |
| `/colonie chantier defaut` | redonne les ordres de départ |
| `/colonie lieux` / `lieux tous` | lieux découverts / tous les lieux du plan (op) |
| `/colonie lieu <id> construire` / `tp` | construit un lieu tout de suite / s'y rend (op) |
| `/colonie monde planifier [taille]` | établit un plan de lieux autour de soi dans un monde ordinaire (op, test) |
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

`<monde>/serverconfig/colonie-server.toml` (créé au premier lancement du monde) :

| Section | Clé | Défaut |
|---|---|---|
| `temps` | `joursParMois` / `moisParAn` | 5 / 12 |
| `population` | `grossesseMinutes` | 20 (1 jour Minecraft) |
| `population` | `ageAdulteMinutes` | 120 (2 h de jeu) |
| `population` | `vieMinMinutes` / `vieMaxMinutes` | 1200 / 1800 (20 h à 30 h) |
| `population` | `chanceNaissanceParJour` | 0,35 (couple éligible) |
| `population` | `affiniteCouple` | 80 (sur 100) |
| `population` | `chanceArriveeParJour` | 0,12 (× attrait de la colonie) |
| `population` | `aTerreSecondes` | 60 |
| `colonie` | `rayon` / `maxColons` / `membresFondation` / `provisionsFondation` / `reputationRecrutement` | 48 / 100 / 5 / 120 / 20 |
| `monde` | `tailleCarte` / `distanceConstruction` / `budgetChantierMs` / `tribut` / `ticksParBloc` | 2048 / 128 / 12 / 0,05 / 10 |

Le calendrier utilise son propre compteur, qui ne recule jamais. Dormir le fait avancer ; un `/time set`
n'a aucun effet dessus.

## Construire

```
./gradlew --no-configuration-cache build       # jar dans build/libs/ → dossier mods/ (Forge 1.21.1, 52.1.x)
./gradlew --no-configuration-cache runClient   # lancer le jeu de développement
```

Le mod vise Java 21 ; ForgeGradle 7 demande en plus un JDK 25 et un JDK 8 sur la machine de build
(sous Debian/Ubuntu : `apt-get install openjdk-25-jdk-headless openjdk-8-jdk-headless`).

### Constructions faites à la main (schématiques)

Les villes et certains bâtiments sont reproduits bloc pour bloc à partir de schématiques déposées dans
`src/main/resources/data/colonie/schematics/` (formats `.schem` Sponge v2/v3 et ancien `.schematic` MCEdit) et
déclarées dans `world/Templates.java`. Le chargeur (`build/Schematic`) met à jour les blocs des versions plus
anciennes, remplace ceux des versions plus récentes par leur plus proche équivalent et retire les blocs
infestés ; `build/SchematicPlacer` les pose par petites étapes, au niveau du terrain.

- **Bourg de départ** : petite ville pauvre et lugubre derrière de hautes murailles (tours, porte à herse),
  de petites maisons toutes habitées ; construit à la création du monde, on apparaît sur sa place.
- **Villes** : Unterlinden (quartier alsacien, loin du départ) et une ville ronde fortifiée ; une famille par
  maison, un seul coffre par maison, prévôt et maîtres des guildes autour de l'hôtel de ville.
- **Une maison pour chacun** : pas plus d'habitants que de lits. Une famille partage sa maison, chacun y a son lit ;
  un enfant ne naît que s'il a un lit, un voyageur ne s'installe que s'il y a un logement libre, et un enfant devenu
  grand prend la première maison vide. Les sans-abri se tiennent à l'angle des murs et des remparts
  (`population/Households`, `population/Corners`, `world/Lodgings`).
- **Routes** de terre entre le bourg et les villes (ponts sur l'eau, lanternes).
- Ajouter une ville : déposer le fichier, puis une ligne dans `Templates.CITIES`.

### Charte graphique

Toutes les couleurs des interfaces sont dans `client/ColonieTheme.java` : une palette de huit couleurs
(parchemin `#D8C39A`, bois sombre `#302019`, or ancien `#C49A45`, confiance `#65A66B`, XP/magie `#548BCC`,
danger `#B94C43`, cuir `#765039`, fond profond `#171512`) et les couleurs qui en dérivent (encres, jauges,
HUD). Le vert est réservé à la confiance, le bleu à l'XP et à la magie, le rouge au danger ; l'or marque les
titres, les sélections et le survol (lueur animée). `tools/gen_gui.py` lit cette même palette pour générer
les textures : après un changement de couleur, relancer `python3 tools/gen_gui.py` puis recompiler.
Les écrans héritent de `ColonieScreen` (fond sombre à la place du flou vanilla).

Les sprites d'interface sont générés par `tools/gen_gui.py` ; les skins des PNJ sont dessinés en jeu par
`client/SkinPainter` (aperçu hors jeu : `tools/SkinPreview.java`). Les blockstates, modèles, recettes et textures sont générés par `tools/gen_data.py` et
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
| `core/network/` | messages réseau (fiche PNJ et quêtes, journal, classes, compétences) |
| `ai/` | `NpcBrain` (cerveau utilitaire), `Action`, `Candidates`, `CraftPlanner` (recettes), `WorkSite` (coffre/établi/fourneau, marché), `ColonistNavigation`, `actions/` (obtenir, ranger, manger, se reposer, couper, miner, cultiver, fondre, patrouiller, chasser, ramasser, replanter) |
| `colony/` (suite) | `Economy` (prix, taxes), `ColonySimulation` (hors chargement), `ColonyCommands` |
| `population/` | `PopulationService` (logements, couples, naissances, morts, arrivées), cimetière et tombes |
| `client/` | rendu, `NpcInfoScreen`, `ClassChoiceScreen`, `CharacterScreen`, `JournalScreen`, `AbilityHud`, touches |
| `world/` | `ColonieWorld` (bordure, chantiers, titres d'entrée), `WorldPlan`/`Site`/`SiteKind`, `SitePlanner`, `Terrain`, `SettlementJob` (disposition, rues, parcelles), `Populator`, `NpcColonyProtection`, `WorldCommands` |
| `build/` | `Blueprint` (plan + rotation), `Buildings` (16 générateurs de bâtiments), `Palette` (matériaux selon le biome), `Placer` (pose étalée sur les ticks) |
| `construction/` | `BuildingType`, `Placement`, `BuildOrder`, `Project`, `ConstructionService` (emplacement, étapes, matériaux), `BuildAction` (le bâtisseur au travail), `OrdersUi`, `Repairs` + `RepairAction` (réparations), Guilde des bâtisseurs : `Guild`, `ProjectOrder`, `SiteScrollItem`, `SiteLife`, `WatchSiteAction` |
| `social/` | `Guilds`, `Vassalage`, `NpcActions` (actions dans la fiche d'un PNJ) |
| `colony/` (phase 7) | `Founding` (camp → colonie), `Recruitment`, `Nobility` (renommée, titres), `TownNames` |
| `quest/` | `QuestDef` (format JSON), `QuestLoader`, `QuestLog` (journal du joueur), `QuestService` |
| `dungeon/` | `DungeonDef`, `DungeonLoader`, `DungeonData` (donjons du monde), `DungeonGenerator`, `DungeonService` (boss) |
