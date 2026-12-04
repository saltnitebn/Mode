# Colonie – document de conception

Mod **Forge 1.21.1 (52.1.x) / Java 21** (porté depuis NeoForge en phase 8) : un RPG médiéval avec gestion de colonie, joué directement dans
Minecraft Java (jar dans `mods/`). Ce document fixe les décisions prises avec le porteur du projet ;
il est mis à jour à chaque phase.

## Décisions validées

| Sujet | Décision |
|---|---|
| Monde | **Type de monde dédié**, carte limitée par la bordure : **2 048 blocs** de côté par défaut (config), agrandissable. 600 chunks (≈ 9 600 blocs) jugé trop grand pour être « plein ». |
| Joueurs | **Solo** d'abord. Données côté serveur pour garder le multijoueur possible plus tard. |
| Donjons | À **faire** : explorer, battre un boss. |
| Fondation | Il faut **au moins 5 personnes** (PNJ recrutés, ou joueurs plus tard), dont **au moins un bâtisseur**, et il faut **apporter des provisions** (nourriture de départ) pour éviter la famine du début. |
| Noblesse | **Aucune classe noble.** On devient noble en le méritant (anobli par un seigneur, ou par la taille/renommée de sa colonie). Vrai aussi pour les PNJ. |
| Classe | Choisie au premier lancement, **définitive** (changement seulement lors d'événements ultra rares). |
| Combat / magie | Système custom léger : mana, 4 compétences actives par classe (touches dédiées, temps de recharge), talents. |
| Compétences | Progressent **à l'usage** (style Skyrim) ; 1 point de talent tous les 5 niveaux. Communes au joueur et aux PNJ. Chaque niveau a un effet visible. |
| Calendrier | 1 mois = 5 jours Minecraft, 1 an = 12 mois (config). |
| Grossesse | **20 minutes** de jeu (= 1 jour Minecraft). |
| Âge adulte | **2 heures** de jeu (= 6 jours Minecraft). |
| Vieillesse | Mort de vieillesse : **oui**. Défaut : entre 20 h et 30 h de jeu (config). |
| Mort | Un PNJ tombe d'abord **à terre** ; un prêtre/un soin peut le sauver dans un délai, sinon mort définitive et **enterrement au cimetière**. |
| Couples | Se forment par **affinité**, sans accord du joueur. **Homme-femme uniquement** (décision du 30/11/2026). |
| Logement | Colonie de taille illimitée, mais il faut des logements. Plus de logements n'amène pas plus de gens ; il peut y avoir des **sans-abri**, des pauvres et des riches. |
| Économie | Les colons **ne donnent pas tout** : chacun garde sa production/son commerce et paie des **taxes** au seigneur (le joueur). |
| Ateliers | Un colon peut travailler sans atelier, mais il est **beaucoup plus productif** avec. |
| Bâtisseur | Ne décide pas du **type** de bâtiment : le joueur lui donne des ordres (« construis des maisons ») et un **mode de placement** (aléatoire, quadrillage, le long d'une route…). Il choisit seul le lieu et la variante, sait quand s'arrêter, consomme les **vrais matériaux** du stock. |
| PNJ | Modèle de joueur avec tenue par métier. 100 PNJ actifs max par colonie (config). |

## Bâtiments principaux

Hôtel de ville, **cimetière**, maisons, cabane du bâtisseur, puis les ateliers des métiers.

**Ordres de départ du bâtisseur** (après la fondation) :
1. sa cabane de bâtisseur ;
2. **5 maisons** (le nombre nécessaire pour les fondateurs) ;
3. la maison du joueur, si le joueur le demande ;
4. les ateliers des métiers des autres fondateurs.

## Classes (9)

| Classe | Kit de départ | Compétences actives (exemples) | Apport à la colonie |
|---|---|---|---|
| Épéiste | épée, bouclier, cuir | charge, parade, cri de guerre | entraîne les gardes |
| Archer | arc, flèches, dague | tir perçant, piège, pistage | chasse, éclaireurs |
| Mage | bâton, grimoire | boule de feu, barrière, lumière, blink | enchantement, laboratoire |
| Prêtre | masse, symbole | soin, bénédiction, purification, relever un blessé | moral, soins, natalité |
| Voleur | dagues, crochets | furtivité, crochetage, vol à la tire | contrebande, renseignement |
| Marchand | bourse, mule | marchandage, estimation, caravane | commerce, prix, recrutement |
| Forgeron | marteau, enclume portable | forge de qualité, réparation, trempe | outils/armes de qualité |
| Paysan | houe, graines, chien | main verte, élevage, endurance | nourriture, croissance |
| Barde | luth | persuasion, inspiration, rumeurs | confiance, arrivants |

Compétences (joueur et PNJ) : combat, tir, magie, soin, furtivité, commerce, persuasion, forge,
cuisine, agriculture, bûcheronnage, minage, construction.

## Architecture (package `fr.colonie`)

```
core/      enregistrements, config, réseau, commandes /colonie
time/      calendrier, âges
skills/    compétences communes joueur/PNJ
player/    classe, mana, sorts, talents, réputation
npc/       entité PNJ : identité, personnalité, compétences, mémoire, confiance, besoins, âge, famille, richesse
ai/        cerveau utility AI, actions, réservations, simulation hors chunks
colony/    colonie : membres, bâtiments, stock, logements, taxes, demandes
building/  base de plans, bâtisseur
world/     type de monde, bordure, structures, peuplement
social/    confiance, recrutement, vassalité, anoblissement
quest/     quêtes data-driven, donjons, boss
client/    rendu, écrans
```

### IA des PNJ (utility AI)
- Toutes les ~20 ticks (décalés par PNJ), le cerveau note les **actions** possibles selon les besoins
  (faim, sommeil, sécurité, logement, social), les **demandes** de la colonie (stocks sous un seuil)
  et le métier/les compétences, puis exécute la meilleure comme une petite machine à états.
- Actions réutilisables entre métiers ; un métier = un ensemble d'actions + préférences.
  Un manque (pas de hache) devient une demande (fabriquer une hache), qui crée d'autres demandes
  (bâtons, planches) : l'enchaînement émerge.
- **Réservations** de blocs/coffres/cibles pour éviter que deux PNJ visent la même chose.
- **Performance** : budget de pathfinding par tick, zones de travail en cache, simulation abstraite
  des colonies non chargées.

### Plans de bâtiments
NBT (format structure vanilla) + JSON de métadonnées (type, niveau, places, métier, style).
Produits d'abord par un **générateur procédural** ; les plans faits à la main (bloc structure) s'ajoutent
dans le même dossier. Le monde et le bâtisseur utilisent la même base.

## Villes de PNJ (phase 6)

### Guildes des grandes villes

Chaque **grande ville** générée possède deux guildes, chacune dans son propre bâtiment, avec un maître de guilde (PNJ).

| Guilde | Rôle |
|---|---|
| **Guilde marchande** | Achète et vend en gros (prix meilleurs qu'au marché pour les membres), propose des **contrats de livraison** (« 64 blés à Valbrune avant la fin du mois »), donne accès aux **caravanes** entre villes. Rang de membre qui monte avec les contrats remplis ; un haut rang fait baisser les prix et ouvre des routes commerciales pour sa colonie. |
| **Guilde des aventuriers** | Tableau de **missions** (chasse, escorte, exploration de ruines, **donjons avec boss**), primes en pièces et en réputation. Rangs (bronze, argent, or…) qui ouvrent des missions plus dures. On peut y **recruter** des aventuriers (gardes, éclaireurs) si leur confiance est au niveau « Ami ». |

Les missions et contrats seront décrits dans des **fichiers de données** (comme les quêtes de la phase 7), pour en ajouter sans toucher au code.

### Noms des villes

Chaque village, ville, château ou abbaye reçoit un **nom unique généré** à la création, affiché à l'entrée (titre à l'écran) et sur la carte.
Construction du nom, façon toponymie médiévale française :

- **préfixe + suffixe** : Val-, Mont-, Beau-, Roche-, Bois-, Fon-, Clair-, Haut-, Gué-… + -brune, -fort, -court, -ville, -bourg, -mont, -lieu, -val, -fontaine… → *Valbrune, Rochefort, Beaucourt, Montlieu, Clairfontaine* ;
- **« Saint- » + prénom** pour les abbayes et les bourgs religieux → *Saint-Aubin, Saint-Gilles* ;
- **complément** selon le relief ou le biome pour les grandes villes → *Rochefort-sur-Mer, Valbrune-les-Bois, Montlieu-le-Haut* ;
- les châteaux prennent le nom de leur seigneur ou du lieu → *Château de Beaucourt*.

Les listes de préfixes et suffixes sont dans un fichier de données modifiable, et deux lieux n'ont jamais le même nom. Les **colonies du joueur** sont nommées par le joueur à la fondation.

## Finitions (phase 8)

- **Forge 1.21.1** : le mod tourne sur Forge (52.1.x), la version proposée par TLauncher. Aucun mixin, aucun
  changement du rendu des joueurs : compatible OptiFine et TLSkinCape.
- **Interfaces médiévales** : cadre de parchemin et bois sombre aux équerres dorées, ruban rouge pour les titres,
  boutons en planches, onglets, jauges, icônes. Fiche PNJ avec portrait 3D, jauges (faim, confiance, santé) et
  onglets (Quêtes, Fiche, Compétences, Souvenirs, Métier) ; journal en livre ouvert ; fiche de personnage ;
  choix de classe ; ordres du bâtisseur ; barre de compétences.
- **Skins des PNJ** : dessinés par le jeu, sans fichier d'image. Chaque métier a sa tenue (chemise à carreaux
  du bûcheron, gilet et casquette à lampe du mineur, chapeau de paille et salopette du fermier, tablier de cuir
  du forgeron, blanc du cuisinier, cotte de mailles et tabard aux couleurs de la colonie pour les gardes…),
  chaque rôle aussi (seigneur à col d'hermine et couronne, dame en robe et voile, prévôt à chaîne d'or, abbé,
  moines et religieuses en habit, maîtres de guilde). Teint selon le climat du lieu de naissance (pâle au
  nord, mat dans les pays chauds), cheveux, barbe et yeux variés, femmes aux bras fins et en jupe, enfants plus
  petits, anciens aux cheveux gris. Les enfants tiennent de leurs parents.

## Feuille de route

| # | Phase | État |
|---|---|---|
| 0 | Fondations : modules, config, calendrier, commandes, banc de test | ✅ fait |
| 1 | PNJ « personnes » : identité, personnalité, compétences, confiance, âge | ✅ fait |
| 2 | Classes et compétences du joueur | ✅ fait |
| 3 | IA autonome, stock, taxes, ateliers | ✅ fait |
| 4 | Population : logements, couples, naissances, vieillesse, mort, cimetière | ✅ fait |
| 5 | Bâtisseur et plans | ✅ fait |
| 6 | Monde : type de monde, bordure, structures peuplées, guildes, noms des villes, vassalité | ✅ fait |
| 7 | Social, quêtes, donjons, fondation, vassalité, anoblissement | ✅ fait |
| 8 | Finitions : portage Forge, interfaces médiévales, skins variés des PNJ | ✅ fait (équilibrage fin : à suivre en jouant) |
