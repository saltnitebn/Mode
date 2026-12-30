# Suivi des fonctions demandées (brigands, justice, caravanes)

Ordre de travail : 5 → 1 → 7 → 3 → 4 → 6 → 8 → 9.

| # | Fonction | État |
|---|---|---|
| 5 | Receleur, objets « Volé » refusés par la guilde marchande | fait, testé en jeu |
| 1 | Pardon : amende au prévôt, pèlerinage à pied jusqu'au pape | fait, testé en jeu |
| 7 | Prison : cachot sous l'hôtel de ville, peine ou amende, évasion possible | fait, testé en jeu (capture par chasseur) |
| 3 | Primes : affiche « Recherché » à la guilde des aventuriers, chasseurs de primes PNJ, prime pour les joueurs | fait, testé en jeu |
| 4 | Rejoindre un clan de bandits : part du butin, embuscades menées avec la bande | fait ; adhésion testée en jeu, embuscade non testable en monde plat |
| 6 | Escortes plus vivantes : phrases du marchand, campement du soir autour d'un feu, lenteur sous la pluie | fait, testé en jeu |
| 8 | Économie visible : cours du marché par ville, baisse à l'arrivée d'une caravane, hausse quand elle est pillée | fait, testé en jeu (receleur) |
| 9 | Caravanes vers châteaux, mines et ports (chemin muletier depuis la ville la plus proche) | fait, testé en jeu |
| 10 | Vraies marchandises : le marchand achète au grenier de départ ce que la ville a en trop (hors argent, outils et réserve de nourriture), les porte dans le coffre de l'âne et les revend au grenier d'arrivée ; ce qu'on prend dans le coffre manque à la cargaison, l'âne tué lâche son coffre, le marchand mort laisse sa cargaison sur la route (ou à la ville la plus proche), sa bourse revient à sa ville | fait, pas encore compilé ni testé en jeu |
| 11 | Charrette des marchands riches : achetée (ou commandée) à l'artisan de la ville, vraie charrette attelée à l'âne avec un coffre (15 + 27 places), un peu plus lente ; rendue au grenier si le marchand renonce ou meurt | fait, pas encore compilé ni testé en jeu |
| 12 | Objets « Roue de charrette » (bâtons, planches, pépite de fer → 2 roues) et « Charrette » (planches, coffre, 2 roues), craftables ; métier d'artisan (atelier : planches + roue) qui fabrique sur commande les objets du mod pour les habitants, un artisan par ville | fait, pas encore compilé ni testé en jeu |
| 13 | Charrette et carrosse visibles (entité « colonie:cart », modèle 3D) : on les pose au sol, on les attelle à un cheval, un âne, une mule ou un chameau (clic droit sur la voiture en selle, ou en tenant la bête en laisse, ou clic droit sur la bête avec la voiture en main), et on conduit soi-même, en selle ou assis sur le siège du cocher (Z/S, Q/D) ; une voiture attelée ne bloque plus la bête ; la charrette a son coffre et on peut en poser un second ; le carrosse (recette : charrette + 2 roues + laine + or) a quatre places assises ; accroupi, un coup la démonte et tout tombe par terre | fait, pas encore compilé ni testé en jeu |
| 14 | Charrettes de plus en plus grandes et chères : charrette (2 coffres), grande charrette (2 coffres doubles, 140 pièces), chariot (4 doubles, 320), fourgon (8 doubles, 700). Chacune se fait avec la précédente, plus de roues et de fer ; on y pose les coffres un à un ; clic droit ouvre un coffre double, accroupi + clic droit passe au suivant | fait, pas encore compilé ni testé en jeu |
| 15 | Cocher : le joueur qui a un carrosse engage un habitant libre (2 émeraudes par jour, 7 jours d'avance, dans la bourse du cocher) ; assis sur le siège, il conduit jusqu'à une ville découverte ; gages finis ou congé : il rentre chez lui à pied | fait, pas encore compilé ni testé en jeu |
| 16 | Compagnies de transport : dans une ville ou un bourg, l'habitant le plus riche (250 pièces) en fonde une, achète un carrosse à l'artisan (ou le commande), engage un cocher ; la voiture attend près de l'hôtel de ville ; la place coûte selon la distance, 70 % au patron, 30 % au cocher ; patron mort : le carrosse revient au grenier | fait, pas encore compilé ni testé en jeu |

Code : `player/Justice.java` (volé, receleur, amende, pèlerinage, prison), `player/Bounties.java` (primes, chasseurs).
Commandes de test (op) : `/colonie joueur <j> meurtre | chasseur | vole | receleurs | approcher <rôle|fence> | action <id|liste>`,
et pour tous : `/colonie prison payer`.

Remarque : dans le monde de test, les maîtres de la guilde marchande sont morts pendant des nuits (zombies)
et ne sont pas remplacés — comportement déjà présent avant ces ajouts, à regarder plus tard.

# Suivi : villes vivantes (deuxième série de demandes)

| # | Demande | État |
|---|---|---|
| 1 | Les villes de PNJ tournent : chacun fait son métier, grenier commun, plus de famine, un maire (le plus avisé, remplacé à sa mort) | fait, testé en jeu (Pierrenoue : fermiers, mineurs, bûcheron au travail) |
| 2 | Garde des villages : un garde par sortie (4 au plus) + une ronde, 5 gardes ; remplacement ; aller-retour entre deux portes en attendant | fait, testé en jeu (Pierrenoue : 4 portes + ronde ; Lounoue : 2 sorties) |
| 3 | Hôtel de ville dans le plus grand bâtiment (jamais l'église), aussi pour les villes existantes | fait (déménagement avec le grenier) |
| 4 | Prêtres à l'église ; panneaux « Hôtel de ville », « Église », « Guilde des marchands », « Guilde des aventuriers » | fait |
| 5 | Amitié et recrutement plus faciles ; quêtes selon le métier (donjons : gardes et mineurs seulement) | fait |
| 6 | Début plus vivant : accueil par le maire, habitants qui parlent, appels à l'aide, disputes, cadeaux | fait |
| 7 | Économie sans cadeau : bourse de 64 pièces, bûcheron à la main au départ, forgeron qui achète bois et minerai et vend les outils, troc, nouveau métier ingénieur (commandes à son atelier) | fait |
| 8 | Marchand et échoppe : il achète à qui veut vendre et revend plus cher ; 1 à 3 échoppes selon la taille de la ville ; le forgeron ne fait que fondre et forger (outils, armes, armures) | fait |
| 9 | Tout passe par les échoppes (plus de grenier ni de vente entre habitants dans les villes à marchand), pain livré aux échoppes, aide aux pauvres payée par le maire, impôt en pièces ; le forgeron compare lingot et minerai + charbon | fait |
| 10 | Ingénieur retiré (tout le monde fabrique à l'établi ; fondre et semer restent réservés au forgeron et au fermier) | fait |

Code : `colony/TownLife.java` (lieux de travail, grenier, maire), `world/GarrisonService.java` (garde des villages),
`world/TownLayout.java` (bâtiments, déménagement de l'hôtel de ville, panneaux), `world/TownEvents.java` (vie de tous les jours).
Commandes de test (op) : `/colonie activite` (ce que font les habitants), `/colonie fluidite` (ce que coûte chaque partie du mod, et les pires saccades), `/colonie plan` et `/colonie plan refaire`.

# Suivi : classe Marchand (troisième série)

| # | Demande | État |
|---|---|---|
| 1 | Acheter / vendre aux échoppes depuis la fiche du marchand, payé en pépites, lingots d'or et émeraudes | fait, testé en jeu (achat d'une pioche, vente de blé et de fer) |
| 2 | Meilleurs prix pour le Marchand (classe, rang de guilde, Marchandage, amitié, Commerce), sans boucle d'achat-revente au même endroit | fait, testé (remise 12 % → 17 % en entrant dans la guilde) |
| 3 | S'acheter des amis : dons d'argent doublés, embauche à prix d'or | fait (embauche : il faut une colonie, non testée en jeu) |
| 4 | Le cercle : Estimation sans cible ou `/colonie cercle` | fait |
| 5 | Guilde des marchands : maîtres remplacés, guilde indiquée au Marchand qui arrive en ville | fait, testé (Odile Barbier, « à 35 blocs vers le nord ») |
| 6 | Écran « Marché » de la maquette | pas fait : la fiche du marchand sert d'écran d'achat pour l'instant |

Code : `social/Commerce.java`. Remarque : des habitants de Pierrenoue sont mis à terre par des zombies et des
creepers en ville (journal « X à terre (…, par Y) ») : les monstres apparaissent dans les grands bâtiments sombres.


# Suivi : monde « isekai » (quatrième série, sans 12, 14 et 16)

| # | Demande | État |
|---|---|---|
| 1 | Le réveil (écran noir, lignes qui apparaissent) avant le choix de classe | fait, testé en jeu |
| 2 | Un don unique utile au départ (Œil du Sage, Sac sans fond, Croissance rapide, Corps de héros, Fortune, Seconde vie) | fait, testé en jeu |
| 3 | Fenêtres « système », niveau de héros, fiche K (niveau, don, titre, exploits) | fait, testé en jeu |
| 4 | Titres avec bonus, au choix dans la fiche K | fait, testé en jeu (Tueur de boss, Noble) |
| 5 | Évaluation des créatures (Œil du Sage, Estimation) | fait, testé en jeu |
| 6 | Rangs F → S et carte de guilde | fait, testé en jeu |
| 7 | Tableau de la guilde : contrats des rangs au-dessus visibles mais verrouillés | fait, testé en jeu |
| 8 | Examen de rang (épreuve de combat hors de la ville, 10 minutes) | fait, testé en jeu (rang E obtenu) |
| 9 | Les habitants réagissent au rang et à la noblesse | fait |
| 10 | Pierres magiques : mana, enchantement, rachat par la guilde | fait, testé en jeu |
| 11 | Donjons à étages, boss tous les 5 étages, débordement sur la ville voisine | fait, testé en jeu (étage 5, horde à Pierrenoue) |
| 13 | Groupe d'aventuriers : 3 compagnons qui suivent, se battent, montent en niveau, rentrent chez eux | fait, testé en jeu (engagement à la guilde, suivi, combat, retour après redémarrage, renvoi) |
| 15 | Boutique / ferme / auberge du joueur, clients selon la réputation | fait, testé en jeu (vente de carottes à Pierrenoue) |
| 17 | Anoblissement par un seigneur pour ses exploits : chevalier, puis baron avec une terre | fait, testé en jeu (Chênebois) |

Code : `player/Gift.java`, `player/GiftEffects.java`, `player/Title.java`, `player/Status.java`, `player/ManaStones.java`,
`player/Party.java`, `social/GuildExam.java`, `social/GuildCard.java`, `social/PlayerShops.java`, `social/Vassalage.java`
(anoblissement), `dungeon/DungeonLife.java` (étages, débordement), `client/AwakeningScreen.java`, `client/GiftChoiceScreen.java`,
`client/StatusHud.java`.

## Suivi : la journée de travail des habitants

Demande : « la journée, chaque PNJ est au travail (hors SDF) ».

| Point | État |
|---|---|
| Horaire d'après l'horloge : travail 7 h – 18 h, soirée chez soi, nuit au lit 19 h – 5 h (un orage ne couche plus personne) | fait, testé en jeu |
| Rien de pressé à faire : l'habitant logé reste à son poste et s'y occupe (au lieu de flâner autour de l'hôtel de ville) | fait, testé en jeu (bourg : tous au travail sauf les enfants) |
| Fermier : chacun son champ ; entre deux récoltes, il soigne ses cultures (elles poussent un peu plus vite) | fait, testé en jeu |
| Bûcheron et mineur des villes : poste rechoisi quand la forêt ou la roche est chargée (avant : bloqués en ville sans arbre) | fait, testé en jeu (bois → coffres → échoppes ouvertes en 4 minutes) |
| Bûcheron sans arbre autour de sa coupe : il va jusqu'à 48 blocs | fait |
| Livrer, manger : le temps de trajet dépend de la distance (les mineurs au fond de la mine n'abandonnent plus en route) | fait |
| Enfants : la journée près du poste d'un parent (ils apprennent le métier), sinon près de la maison | fait, testé en jeu |
| Sans-abri, gens de passage, compagnons : non concernés | fait |

Code : `ai/WorkDay.java` (horaire), `ai/actions/WorkShiftAction.java` (au poste), `ai/actions/FarmAction.java` (champs, soins),
`ai/actions/IdleAction.java` (soirée, enfants), `colony/TownLife.java` (postes des villes), `ai/actions/ChopTreeAction.java`.
Débogage : `/colonie habitants` montre le poste de chacun, sa distance et les parents des enfants.

# Suivi : le marchand démarche les travailleurs (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Les travailleurs dont le poste est hors de la ville (bûcheron aux bois, mineur, fermier aux champs, et tout autre métier dont le coffre est au-delà des dernières maisons) rangent leur production dans le coffre de leur poste et rentrent dormir en ville | fait, compilé |
| 2 | Le marchand apprivoise un âne ou une mule sauvage des alentours et le bâte avec un vrai coffre (aucune bête n'apparaît de rien) | fait, compilé |
| 3 | Avec son âne, il va au poste le plus garni, attend le travailleur, lui propose un prix ; ils marchandent tour par tour (le travailleur cède selon son goût de l'argent, sa bourse, son coffre plein ; un bon marchand cède moins vite) | fait, compilé |
| 4 | Marché conclu : le marchand charge son âne, paie le travailleur (qui paie l'impôt de la ville en pièces), rentre et range la marchandise dans son échoppe | fait, compilé |
| 5 | Sans marchand à âne, ou coffre du poste plein : le travailleur vend à l'échoppe comme avant | fait, compilé |

Code : `social/Peddlers.java` (bête, postes, marchandage, règlement), `ai/actions/PeddleAction.java` (la tournée),
`ai/actions/PackAnimalAction.java` (apprivoiser l'âne), `ai/actions/DepositAction.java` (production gardée au poste).

## Suivi : les saisons

| Fonction | État |
|---|---|
| Quatre saisons tirées du calendrier du mod (3 mois chacune, 15 jours Minecraft par défaut) ; le monde commence le 1er avril ; la saison s'affiche avec la date et chaque changement est annoncé | fait, pas encore compilé ni testé en jeu |
| Cultures : l'hiver plus rien ne pousse à ciel ouvert, l'automne 40 % de pousse en moins ; sous un toit (serre en verre), sous l'eau ou hors de la surface, rien ne change ; le fermier ne sème ni ne laboure dehors l'hiver ; la production hors chargement suit la même règle | fait, pas encore compilé ni testé en jeu |
| Prix de la nourriture selon l'offre et la demande : stocks réels de la ville (grenier + échoppes) comparés aux rations voulues pour la saison (6 par habitant, 12 à l'automne, 10 l'hiver) ; de -30 % (abondance) à +60 % (disette) ; s'applique aux achats entre habitants, aux échoppes du joueur et aux caravanes ; ligne « Saison » sur la fiche du marchand et du maître de guilde | fait, pas encore compilé ni testé en jeu |
| Vie des habitants : à l'automne et l'hiver, après le travail, les familles achètent (comptant) de la nourriture et la rangent au garde-manger, jusqu'à 6 rations par habitant ; l'hiver on a un quart de faim en plus ; la ville garde 2× plus de nourriture (1,6× l'hiver) au lieu de la vendre aux caravanes | fait, pas encore compilé ni testé en jeu |

Rien n'est créé ni détruit par les saisons : elles changent le rythme de la nature, et les prix suivent les stocks.
Réglage : `saisons = false` dans `config/colonie-server.toml` (section `temps`) les désactive.
Code : `time/Season.java`, `colony/Seasons.java`, `ai/actions/ProvisionAction.java`.
# Suivi : la vie sociale des habitants (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | La taverne le soir (18 h – 20 h) : un habitant sur trois environ (plus s'il aime la compagnie) va chez le cuisinier de la ville ; s'il a faim et de quoi payer, il y soupe d'une portion prise au coffre du tavernier et payée au tavernier. Coffre vide : on cause sans manger | fait, compilé |
| 2 | La fête du mois (dernier jour de chaque mois) : toute la ville, enfants compris, devant l'hôtel de ville jusqu'à 21 h ; on danse, on se lie ; une portion chacun prise au grenier, jamais en dessous de la réserve (2 portions par habitant). Grenier trop maigre : fête annulée | fait, compilé |
| 3 | Les noces : un couple qui se forme en ville fait la fête le soir même | fait, compilé |
| 4 | Mariages entre villes voisines (moins de 600 blocs) : un célibataire libre d'une ville de PNJ épouse le meilleur parti d'une ville voisine et part vivre chez son conjoint, à pied, avec sa bourse et les nouvelles de chez lui. Jamais pris dans une colonie de joueur (qui peut, elle, accueillir le conjoint) | fait, compilé |
| 5 | Les rumeurs : une nouvelle (pillage, raid, clan, prime, noce) naît dans la ville la plus proche ; seuls les témoins (160 blocs) l'apprennent tout de suite. Elle voyage par les caravanes et le bouche-à-oreille (villes voisines, plus vite avec une taverne), s'oublie au bout de 30 jours. Les habitants la racontent au joueur (en ville, et à la taverne le soir). Option `nouvellesParRumeurs` pour revenir aux annonces à tout le monde | fait, compilé |

Code : `social/SocialLife.java` (rumeurs, fêtes prévues, tick quotidien), `social/Taverns.java`, `social/Festivals.java`,
`social/Marriages.java`, `ai/actions/EveningAction.java` (la soirée : taverne ou fête).
Les brigands attaquaient déjà les caravanes avant ce travail (`world/Bandits.java` : embuscades sur le papier et en vrai).

# Suivi : l'éleveur d'ânes, de mules et de chevaux (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Nouveau métier : l'éleveur (atelier « Écurie de l'éleveur », recette : planches, ballot de foin, laisse). Un par ville ; il tient un enclos dans un pré à la sortie de la ville | fait, compilé |
| 2 | Il se fait un couple d'ânes et un couple de chevaux en apprivoisant des bêtes sauvages du pays (rayon 128 blocs autour de l'hôtel de ville), qu'il ramène à l'enclos | fait, compilé |
| 3 | Vraie reproduction : il nourrit un couple d'un ballot de foin par bête (foin acheté au marché ou fait de blé), le couple est en chaleur et le jeu fait naître le petit. Âne + âne = âne, cheval + cheval = cheval, cheval + ânesse = mule (stérile). Il fait naître ce qui manque le plus à vendre | fait, compilé |
| 4 | Les petits grandissent dans l'enclos ; les reproducteurs ne sont jamais vendus. Les bêtes à vendre en trop vont à l'écurie (6 places, vraies bêtes sauvegardées) pour être vendues même quand personne n'est là | fait, compilé |
| 5 | Le marchand achète son âne (ou sa mule) de bât à l'éleveur ; faute d'éleveur ou de bête à vendre, il apprivoise une bête sauvage comme avant | fait, compilé |
| 6 | Les caravanes achètent leur âne à l'éleveur de la ville où elles font halte, le gardent d'un voyage à l'autre, le perdent s'il meurt ; sans éleveur sur leur route, elles louent un âne comme avant | fait, compilé |
| 7 | Les compagnies de transport achètent leur cheval de trait à l'éleveur et le gardent à la remise ; s'il meurt, elles en rachètent un. Sans éleveur en ville (ou après une demi-heure sans cheval à vendre), la ville prête un cheval comme avant | fait, compilé |
| 8 | L'argent de chaque vente va à l'éleveur, qui paie l'impôt de la ville. Une bête rendue (compagnie fermée, caravane finie) revient à l'écurie d'un éleveur, ou est lâchée en ville : elle ne disparaît pas | fait, compilé |

Prix : âne 30 pièces, mule 45, cheval 60.
Code : `social/Breeders.java` (enclos, écurie, vente), `ai/actions/BreedAction.java` (attraper, marier),
`ai/actions/PackAnimalAction.java`, `transport/Coaches.java`, `world/Caravans.java`.
Reste : les ânes « de louage » des caravanes et les chevaux prêtés des compagnies sans éleveur viennent encore de rien.

# Suivi : les bâtisseurs réparent les dégâts (décembre 2026)

Demande : « il faut que les bâtisseurs réparent les dégâts : un creeper pète, ils réparent (payés par le maire / seigneur / roi) ».

| Point | État |
|---|---|
| Les blocs détruits dans une ville sont notés avec ce qu'ils étaient (explosions : creeper, TNT, boule de feu, Wither ; monstres : enderman, zombie qui enfonce une porte, Wither qui creuse) | fait, testé en jeu (TNT au bourg : 108 blocs notés) |
| Ce que le seigneur fait sauter lui-même dans sa colonie n'est pas noté ; la végétation non plus (elle repousse) | fait |
| Hôtel de ville, ateliers, cimetière et tombes ne sautent plus | fait, testé en jeu |
| Le bâtisseur remet les blocs par le bas, tels qu'ils étaient (portes et lits en deux moitiés, texte des panneaux) ; réparer passe avant les chantiers neufs | fait, testé en jeu |
| Rien ne se crée : débris ramassés, puis coffre du bâtisseur et grenier de l'hôtel de ville, puis achat à l'échoppe sur le trésor ; ce qui se fabrique est fabriqué ; sinon achat à un habitant (pavés au mineur) | fait, testé en jeu (débris, grenier) |
| Un matériau que personne n'a ne bloque pas les autres : le bâtisseur cherche chaque matériau à tour de rôle | fait, testé en jeu (terre puis pavés) |
| Test complet : TNT au bourg + maison de test (porte, lit, panneau, torche, vitre, toit) → 176 blocs remis, 176 pièces payées, plus aucun dégât ; porte, lit, panneau (avec son texte), torche et vitre remis à l'identique ; un bâtisseur mort étouffé dans le cratère → corrigé (il ne pose plus de bloc sur quelqu'un) | testé en jeu |
| Payé une pièce par bloc sur le trésor ; message de fin : qui a réparé, combien de blocs, qui a payé (roi, seigneur ou maire) | fait, testé en jeu |
| Ville de PNJ sans bâtisseur : le maire / seigneur / roi en nomme un | fait |
| Colonie du joueur : message s'il n'y a pas de bâtisseur, ou s'il manque un matériau qu'on ne fabrique pas | fait |

Code : `construction/Repairs.java` (dégâts notés, sauvegarde, nomination), `construction/RepairAction.java` (la réparation),
`ai/Candidates.java` (le bâtisseur répare, fabrique le matériau manquant). Débogage : `/colonie degats`.

Limites connues : le bois est remis avec les planches qu'a le bâtisseur (toit de chêne refait en sapin s'il n'a que du
sapin) ; les vitres ne tombent pas quand elles explosent, il faut en fabriquer ou en acheter ; un dégât non réparé en
dix jours est oublié.
## Contrats de la guilde des aventuriers (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Les contrats pour le joueur ne se prennent et ne se rendent qu'à la guilde des aventuriers (chez le maître de guilde, membres seulement) | fait, compilé |
| 2 | De vrais habitants (de la ville de la guilde et des villages PNJ à moins de 900 blocs) affichent leurs besoins : 5 contrats au plus par guilde, 3 en cours au plus par joueur | fait, compilé |
| 3 | Livrer : ce dont le métier de l'habitant a besoin (charbon au forgeron, blé au cuisinier, os en poudre au fermier, pain à une famille…). Les objets vont à l'habitant, qui les range chez lui | fait, compilé |
| 4 | Chasser un loup : un loup affamé rôde à 60-140 blocs de la ville ; un loup sauvage du coin s'il y en a, sinon il sort du bois quand l'aventurier approche. Seul celui qui a pris le contrat le remplit en l'abattant | fait, compilé |
| 5 | Retrouver un enfant perdu : un vrai enfant de la ville disparaît, il attend dans la campagne ; quand l'aventurier s'en approche, il rentre à pied chez ses parents | fait, compilé |
| 6 | Rien ne naît de rien : la paie sort de la bourse de l'habitant à l'affichage et la guilde la garde ; elle revient à l'habitant si personne ne réussit à temps (4 jours pour prendre, 2 jours pour faire), ou à la caisse de sa ville s'il est mort | fait, compilé |

Les escortes de caravanes et les primes restent affichées à la guilde, comme avant.
Code : `social/Contracts.java` (tableau, paie gardée, loup, enfant perdu), branché dans `social/NpcActions.java` et `core/ServerEvents.java`.

# Suivi : mémoire et réputation des habitants (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Les habitants se souviennent de ce que le joueur a fait devant eux : aide (défendre un habitant contre un monstre), soin, agression, vol pris sur le fait, meurtre (nouveau souvenir « M'a vu tuer quelqu'un », −40) | fait, compilé |
| 2 | Sans témoin, rien : un vol réussi ou un meurtre que personne n'a vu ne coûte aucune réputation | fait, compilé |
| 3 | Ils en parlent : l'acte devient une rumeur qui naît dans la ville de la victime (ou la plus proche). Toute la ville l'apprend (réputation de la ville, souvenir « on m'a raconté » chez chaque habitant qui n'a pas vu), puis la rumeur voyage par caravanes et bouche-à-oreille ; une ville qui l'apprend plus tard réagit à moitié | fait, compilé |
| 4 | On en parle longtemps selon la gravité : aide et soin 20 jours, agression 30, vol 45, meurtre 120. Une bonne action ne fait parler qu'une fois par jour et par ville, et ne monte pas la réputation d'une ville au-delà de 40 (la suite se gagne par les quêtes) | fait, compilé |
| 5 | Les prix changent : la réputation de la ville donne jusqu'à ±12 % ; un vendeur méfiant fait payer 10 % de plus | fait, compilé |
| 6 | L'accueil change : un habitant qui vous hait refuse de parler et de commercer ; une ville où votre réputation est ≤ −60 ne commerce plus avec vous ; à ≤ −30 le maire ne vous souhaite pas la bienvenue. Un ami vous accueille chaleureusement, une ville où vous êtes connu vous reconnaît | fait, compilé |

Code : `social/Reputation.java` (actes, réputation, prix, accueil), `social/SocialLife.java` (rumeurs qui parlent
d'un joueur), `npc/TrustEvent.java`, `npc/NpcEvents.java`, `npc/ColonistEntity.java`, `player/AbilityEffects.java`,
`world/Caravans.java`, `social/Commerce.java`, `world/TownEvents.java`.
Reste : la réputation ne s'efface pas avec le temps ; le pardon de la justice (amende, pèlerinage) n'efface pas
encore la réputation des villes, seulement le statut de hors-la-loi.

## Religion, calendrier et pèlerinages (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Messe le dimanche (un jour sur sept) et les jours saints, 9 h – 10 h 30 : le prêtre (ou le pape) célèbre à son église, les cloches sonnent, les habitants y vont selon leur foi (les gardes restent à leur poste) | fait, compilé |
| 2 | La quête : chaque fidèle donne 1 à 3 pièces selon sa bourse, de sa bourse à celle du prêtre ; le pauvre ne donne rien. Le lendemain, l'aumône : ce que le prêtre a au-delà de 120 pièces va, 2 par 2, aux habitants qui ont moins de 10 pièces | fait, compilé |
| 3 | Un jour saint au milieu de chaque saison : Pâques, la Saint-Jean, la fête des Moissons, Noël. Messe le matin, banquet le soir (le banquet du grenier des fêtes, au-delà de la réserve ; pas de banquet si le grenier est maigre) | fait, compilé |
| 4 | Pèlerinages : chaque jour saint, jusqu'à 2 habitants pieux par ville partent à pied vers la ville du pape (moins de 3000 blocs), sinon l'église voisine (moins de 1200 blocs). Ils laissent 5 pièces d'offrande au clergé du sanctuaire, échangent les nouvelles, prient à l'église si un joueur est là, puis rentrent à pied | fait, compilé |

Rien ne se crée : la quête, l'aumône et l'offrande passent d'une bourse à une autre ; sans clergé au sanctuaire, l'offrande va au trésor de la ville.
Option de configuration : `religion` (section monde).
Code : `social/Religion.java`, `ai/actions/MassAction.java`, `ai/actions/PilgrimAction.java`.

# Suivi : les ambitions des habitants (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Chaque adulte peut avoir un rêve, choisi selon sa personnalité, son métier, ses compétences, sa famille et sa ville : ouvrir sa boutique, sa forge, sa taverne ou son élevage (un journalier, dans le métier où il est le meilleur) ; devenir chevalier (un garde aguerri, combat 12 ou plus, dans une ville qui a un seigneur ou dans la colonie d'un joueur) ; quitter sa ville pour une ville voisine plus prospère (un célibataire libre d'une ville de PNJ) ; doter son enfant | fait, compilé |
| 2 | Il économise avec ses vraies pièces : chaque jour, une part de ce qu'il a au-delà de 20 pièces (80 pour un marchand), plus s'il aime l'argent. En cas de coup dur (moins de 5 pièces), il reprend de quoi vivre dans son épargne | fait, compilé |
| 3 | Le rêve se réalise avec de vrais échanges : le droit d'établissement va au trésor de la ville et il prend un atelier libre de ce métier ; le futur chevalier achète son épée et sa cotte de fer au forgeron ou à l'échoppe (objets réels du coffre, payés au vendeur), puis paie l'adoubement au seigneur ; celui qui part emporte son épargne et fait le chemin à pied ; la dot va dans la bourse de l'enfant devenu grand | fait, compilé |
| 4 | Rien ne se perd : s'il renonce (rien n'avance pendant 120 jours, ou il devient autre chose), s'il part ou s'il meurt, l'épargne retourne dans sa bourse (donc à ses héritiers) et l'équipement réuni rejoint ses affaires | fait, compilé |
| 5 | Le joueur peut aider : le rêve s'affiche sur la fiche ; l'habitant en parle au joueur qu'il connaît (confiance 10 ou plus) quand il passe tout près, une fois par jour au plus ; boutons « donner 10 pièces » et « donner ce qui manque » ; un don d'argent (Maj + clic) va dans l'épargne, l'épée ou la cotte offerte au futur chevalier rejoint son paquetage. Quand le rêve se réalise, ceux qui l'ont aidé gagnent beaucoup de confiance | fait, compilé |
| 6 | Dans une colonie de joueur : le seigneur adoube lui-même le garde prêt (bouton « Adouber », le prix va au trésor), et on le prévient quand il manque un atelier à celui qui veut ouvrir le sien | fait, compilé |

Code : `npc/Ambition.java` (le rêve, l'épargne, le paquetage, les aides), `social/Ambitions.java` (tout le reste),
appelé chaque jour depuis `social/SocialLife.java`, et toutes les 5 secondes pour un habitant chargé (`ColonistEntity`).
À vérifier en jeu : l'équipement du nouveau chevalier (épée en main, cotte portée) et sa garde.
# Suivi : la politique entre les villes (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Les puissances : chaque château, ville (celle du roi comprise), le bourg, et la colonie libre d'un joueur. Leurs terres : elles-mêmes et tous leurs vassaux. Abbayes et villages libres ne font pas la guerre | fait, compilé |
| 2 | Les humeurs entre puissances (-100 à 100) bougent pour de vraies raisons : chaque caravane entre deux puissances rapproche (+1 par jour, +2 avec un pacte de commerce), convoiter la même mine ou le même port, ou la mine d'un voisin, éloigne (-1 par jour), le temps apaise | fait, compilé |
| 3 | Les traités : pacte de commerce (humeur 30), alliance (humeur 60 et un ennemi commun), trêve de 40 jours après chaque guerre. Ils durent 60 jours et se renouvellent si l'humeur tient | fait, compilé |
| 4 | Les guerres pour une ressource rare : une puissance qui hait sa voisine (humeur -60), convoite une de ses mines ou un de ses ports (ou une mine libre que l'autre convoite aussi), a 150 pièces au trésor et une armée au moins aussi forte, lui déclare la guerre. Deux guerres au plus en même temps (option `guerresMax`). Les alliés de chacun envoient la moitié de leurs hommes | fait, compilé |
| 5 | L'armée : les gardes formés, chevaliers et barons de toutes les terres (deux gardes restent aux portes de chaque ville). Solde de 1 pièce par soldat et par jour, du trésor à leur bourse ; sans solde 5 jours, l'armée se débande | fait, compilé |
| 6 | Les batailles, tous les 3 jours, à un endroit annoncé d'avance (aux deux tiers du chemin vers la mine disputée). Le vaincu perd environ 22 % de ses hommes, le vainqueur 8 % : ils meurent pour de bon (héritage, tombe). Les survivants gagnent de l'expérience | fait, compilé |
| 7 | Les sièges : après deux victoires d'avance, l'attaquant assiège la mine ou le port (ou la ville ennemie). La ville assiégée ne reçoit plus ni caravane ni livraison des fermes : elle vit sur son grenier et se rend quand il ne nourrit plus ses gens. Sinon, assaut tous les 3 jours, les défenseurs comptent une fois et demie | fait, compilé |
| 8 | La fin : le vainqueur prend la ville disputée (elle lui verse désormais son tribut) et pille un quart de son trésor ; un attaquant repoussé paie des réparations (un quart de son trésor, 150 au plus) ; au bout de 45 jours, paix blanche. Tout passe d'un trésor à l'autre | fait, compilé |
| 9 | Les mercenaires : le camp le plus faible engage des habitants sans atelier des villes à guilde des aventuriers (jamais chez l'ennemi), prime d'avance et 3 pièces par jour ; sans solde ils rentrent chez eux. Le joueur en guerre en engage aussi, à la guilde des aventuriers | fait, compilé |
| 10 | Le joueur chez un seigneur, le roi ou un bourgmestre : « Affaires du royaume », « Offrir son épée » à un camp (présent à moins de 128 blocs du champ de bataille le jour venu, il compte dans la bataille et touche sa part au trésor de son camp ; réputation en plus chez eux, en moins chez l'ennemi) | fait, compilé |
| 11 | La diplomatie du joueur qui tient une colonie libre : présent (20 pièces, +5 d'humeur), pacte de commerce, alliance, rompre un traité, acheter la paix, déclarer la guerre (3 soldats et 50 pièces au trésor). L'argent va au trésor de l'autre | fait, compilé |
| 12 | Les PNJ ne déclarent pas la guerre aux colonies des joueurs, sauf avec l'option `guerresContreJoueurs` | fait, compilé |

Les nouvelles (déclarations, batailles, sièges, traités) naissent sur place et voyagent comme les rumeurs.
`/colonie politique` : les affaires de sa colonie libre (tout le monde pour un opérateur). Option `guerres` pour tout couper.
Code : `politics/Realms.java` (puissances, terres, armées), `politics/Diplomacy.java` (humeurs, traités, guerres, sauvegarde),
`politics/Wars.java` (chaque jour), `politics/Politics.java` (joueur, commande, liens avec les caravanes et les fermes).
Reste : les armées se battent sur le papier (les soldats restent visibles chez eux entre deux batailles) ; pas encore de
bataille jouée en vrai sous les yeux du joueur.

## Guilde des bâtisseurs (décembre 2026, non compilé)

| Fonction | Où | État |
|---|---|---|
| Table des plans (clic droit sur la hutte du bâtisseur), 3 commandes max, paiement bloqué en séquestre | construction/Guild, client/GuildPlansScreen | à tester en jeu |
| Parchemin de chantier + hologramme vert/rouge, rotation shift + molette | construction/SiteScrollItem, client/Hologram | à tester en jeu |
| Requêtes des habitants (sans-abri, refuge plein, gardes, atelier trop petit), acceptées +5 / refusées −3 | Guild.needs/dailyRequests, menu de l'hôtel de ville (clic droit) | à tester en jeu |
| Villes PNJ : le chef commande seul tous les 5 jours (ColonieConfig.DAYS_PER_MONTH) | Guild.chiefReview, TownLife.run | à tester en jeu |
| Chantier vivant : palissade, panneau, échafaudage, pause faute de matériaux, badauds | construction/SiteLife, BuildAction, WatchSiteAction | à tester en jeu |
| Inauguration : cloche, feux d'artifice du grenier, confiance +5 | SiteLife.inaugurate | à tester en jeu |
# Suivi : épidémies, guérisseur et quarantaine (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Trois maladies : la fièvre (l'hiver, les villes serrées ; rarement mortelle sauf pour les vieux et les enfants), le flux (quand la ville a faim), la peste (n'apparaît que dans les ports, très contagieuse, souvent mortelle) | fait, compilé |
| 2 | Contagion une fois par jour : beaucoup sous le même toit qu'un malade, un peu en croisant des malades en ville. La faim et l'hiver aident la maladie ; un malade soigné contamine moins. Après guérison, on est immunisé un temps (90 jours pour la fièvre, 120 pour le flux, 400 pour la peste) | fait, compilé |
| 3 | Les caravanes : une caravane qui part d'une ville malade emporte la maladie une fois sur deux, et la donne à un habitant de la ville où elle arrive (au marché) | fait, compilé |
| 4 | Nouveau métier : le guérisseur (atelier « Officine du guérisseur », recette : planches, fiole vide, une fleur). Un dans les villes, le bourg, les ports et les abbayes | fait, compilé |
| 5 | Les remèdes sont de vraies herbes : fièvre = 2 marguerites ou pissenlits, flux = 3 baies sucrées, peste = 1 allium (l'ail), 1 coquelicot (le pavot) et 1 houstonie bleue (le bleuet). Le guérisseur les cueille autour de son officine (40 blocs : les fleurs sont arrachées, les baies cueillies sur le buisson qui repousse), et en achète au marché pendant une épidémie | fait, compilé |
| 6 | Le guérisseur prend le remède dans son coffre, va au chevet du malade, le soigne (les herbes sont consommées) et se fait payer la consultation (4, 6 ou 12 pièces, de la bourse du malade à la sienne ; un pauvre paie ce qu'il peut). Soigné, on guérit deux fois plus vite et l'on risque quatre fois moins de mourir | fait, compilé |
| 7 | Les malades gardent le lit le jour (ils se lèvent pour manger), traînent la jambe, éternuent ; on les voit sur leur fiche. Le joueur peut soigner un malade : clic droit avec une herbe du remède en main, s'il a tout le remède dans son sac | fait, compilé |
| 8 | La quarantaine : à 5 malades de fièvre, 3 de flux, ou 1 seul de peste, le maire ferme la ville. Les caravanes n'en sortent plus et n'y entrent plus (elles attendent au marché), la taverne et la fête sont fermées, les malades ne contaminent plus que leur maison. Levée après 3 jours sans malade | fait, compilé |
| 9 | Les nouvelles (épidémie, quarantaine, fin) passent par les témoins et les rumeurs ; le seigneur d'une colonie est prévenu. Les morts sont enterrés avec leur cause (« mort de la peste ») | fait, compilé |

Option `epidemies` (section population) pour tout couper. Commande de test : `/colonie epidemie fever|flux|plague`
(la ville la plus proche tombe malade).
Une ville que personne ne voit « dort » : sa maladie reprend quand un joueur revient, et l'on ne meurt que sous les
yeux du monde (habitant chargé), comme pour le reste de la vie des villes.
Code : `health/Disease.java`, `health/Epidemics.java` (contagion, quarantaine, caravanes, remède),
`ai/actions/SickAction.java`, `ai/actions/HealAction.java`, `ai/actions/HerbAction.java`.

# Suivi : une vie avant le joueur (décembre 2026)

Check-up de cohérence « comme dans la vraie vie » : à la génération, les habitants d'une ville de PNJ naissaient
les mains vides, avec un savoir-faire tiré au hasard, sans atelier, sans stock, et les châteaux et abbayes n'avaient
même jamais leur bourse. Désormais ils vivent là depuis des années.

| # | Incohérence trouvée | Correction | État |
|---|---------------------|------------|------|
| 1 | Un bûcheron pouvait être nul en bûcheronnage et bon en forge (compétences tirées au hasard) | Le savoir-faire du métier suit les années de métier (apprenti vers 16 ans) : un vieux bûcheron a de la bouteille | fait, compilé |
| 2 | Tout le monde démarrait le sac vide et devait fabriquer ses outils | Chacun a l'outil de son métier, usé (20 à 60 %), en fer s'il est expérimenté : hache, pioche, houe, épée ; plus ce qu'il porte (bûches et pousses, torches, semences, matériaux) et un casse-croûte | fait, compilé |
| 3 | Les coffres, établis et fours des ateliers n'étaient pas reconnus : l'artisan fabriquait un deuxième coffre | L'habitant prend son atelier tout de suite ; le coffre, l'établi et le four qui y sont deviennent les siens. Un métier à échoppe sans coffre en a un à son poste | fait, compilé |
| 4 | Échoppes et ateliers vides au démarrage | Le marchand a son étal garni (pain, semences, torches, laine, cuir, charbon, outils de pierre), le cuisinier son blé, son pain, sa viande et ses plats, le forgeron son fer et son charbon, l'artisan ses planches, le guérisseur ses simples, l'éleveur son foin | fait, compilé |
| 5 | Garde-mangers vides : tout le monde courait acheter à manger dès la première heure | Chaque maison a du pain, des légumes et des pommes pour quelques jours, selon le nombre de bouches | fait, compilé |
| 6 | Grenier de l'hôtel de ville rempli au forfait (même quantité pour un hameau et une capitale) | Réserves à la mesure de la ville : une semaine de pain par tête, des semences par fermier, charbon et fer selon la taille | fait, compilé |
| 7 | Bourse donnée seulement dans les villes et bourgs, jamais aux seigneurs des châteaux ni aux abbés | Bourse selon le rang donnée à tous dès le peuplement, plus l'épargne d'une vie de travail (jusqu'à +50 % pour un vieil artisan, rien pour les sans-métier) | fait, compilé |
| 8 | Aucun lien à part les couples | Voisins, collègues du même métier, cousins (même nom, autre maison) se connaissent ; tout le monde connaît un peu le marchand et l'aubergiste | fait, compilé |

C'est la **dot de départ du monde** : le seul moment où des objets et de l'argent apparaissent sans trace (le fruit
de la vie passée). Tout est fait en une fois, dans `population/Backstory.java`, et compté dans le journal
(« Vie passée de la ville… : N habitants, X objets et Y pièces hérités du passé »). Seuls les nouveaux lieux en
profitent : une ville déjà peuplée dans une vieille sauvegarde garde son état.

Restent créés de rien après le démarrage (à traiter à part) : la livraison quotidienne de pain et de graines
(`TownLife.supply`), la production hors ligne (`ColonySimulation`), les récompenses en objets de certaines quêtes.

# Suivi : apprentis et transmission des ateliers (décembre 2026)

Avant, un artisan qui mourait laissait son atelier vide : son coffre et son stock restaient sans maître jusqu'à ce
qu'un inconnu prenne la place, et un vieil artisan travaillait jusqu'à sa mort. Désormais le métier se transmet.
Tout est dans `population/Apprenticeship.java` (chaque jour depuis `SocialLife.tick`, et à la mort depuis
`PopulationService.onDeath`, juste après l'héritage).

| # | Comportement | Détail | État |
|---|--------------|--------|------|
| 1 | Un artisan confirmé prend un apprenti | Métier hors garde, atelier ou coffre de travail, niveau 15 au moins. Il choisit d'abord son propre enfant, puis la famille, ceux qu'il apprécie, les plus doués ; un enfant d'au moins 12 ans ou un jeune sans atelier jusqu'à 25 ans. Un seul apprenti par maître | fait, compilé |
| 2 | L'apprenti suit son maître | Pendant les heures de travail, l'enfant apprenti passe la journée à l'atelier de son maître (et non plus près d'un parent) | fait, compilé |
| 3 | Il progresse | Chaque jour, de l'expérience dans le métier du maître (plus le maître est habile, plus il apprend), jamais au-delà de deux niveaux sous lui. Devenu adulte sans métier, il prend celui de son maître (compagnon). Aucune pièce ne bouge (ni gages ni frais) | fait, compilé |
| 4 | Le vieil artisan passe la main | À 60 ans et plus, quand son compagnon est adulte, sans atelier à lui et au niveau 15, il lui cède son atelier et prend sa retraite (le maire et la maintenance ne lui redonnent plus de métier) | fait, compilé |
| 5 | À sa mort, l'atelier reste dans le métier | Il va au compagnon prêt, sinon à un enfant adulte sans atelier (de préférence du même métier). Sans successeur, l'atelier reste libre comme avant | fait, compilé |
| 6 | Rien n'est créé ni perdu | Le bâtiment, le coffre et son stock, l'établi, le four changent de main (mêmes blocs, même stock). Les outils de métier (hache, pioche, houe) passent du sac du maître au coffre de l'atelier ; si le successeur avait son propre coffre, son contenu est versé dans celui de l'atelier (le reste reste dans le sien). L'âne du marchand suit l'échoppe. La bourse et les affaires personnelles suivent toujours l'héritage | fait, compilé |

La fiche du PNJ affiche « Apprenti de X (métier), niveau N », « Maître de Y » ou « Artisan retraité ». Les
nouvelles (apprentissage, compagnon) sont dites aux joueurs présents dans la ville ; la transmission d'un atelier
devient une nouvelle du monde (témoins, puis rumeur) et le seigneur d'une colonie de joueur est prévenu.

Limites : à la mort, les outils que le maître portait tombent par terre là où il meurt (comme avant) ; les bêtes
de l'éleveur ne changent pas de propriétaire (seul l'âne du marchand suit).

Ces trois dernières sources ont été branchées sur de vrais stocks (voir ci-dessous).

# Suivi : plus rien ne naît de rien dans l'économie (décembre 2026)

| # | Source créée de rien | Correction | État |
|---|----------------------|------------|------|
| 1 | Livraison quotidienne de pain et de graines « des fermes des alentours » (`TownLife.supply`) | Le pain vient du coffre des cuisiniers de la ville (ils en gardent 8), les graines du coffre des fermiers (ils en gardent 16). L'échoppier paie de sa bourse, le grenier de l'hôtel de ville paie avec le trésor. Sans pièces ou sans producteur, rien n'arrive : une ville sans fermiers ni cuisiniers finit par avoir faim | fait, compilé |
| 2 | Cuisinier hors ligne : du pain sans blé (`ColonySimulation`) | 3 blés pour 1 pain, pris dans sa réserve ou achetés en pièces à un fermier de sa ville (réserve hors ligne) ; sans blé, pas de pain | fait, compilé |
| 3 | Fermier hors ligne sans champ qui récoltait quand même | Sans champ (poste), pas de récolte. Le bûcheron et le mineur prennent toujours à la nature (arbres, roche), comme en jeu | fait, compilé |
| 4 | Récompenses en objets des quêtes données de rien | Prises dans le sac du donneur, puis son coffre de travail, puis le grenier de sa ville ; ce qui manque n'est pas donné (message « réserves maigres »). Les objectifs de la colonie, sans donneur, ne donnent plus d'objets | fait, compilé |

Volontairement gardé : la dot de départ du monde (`Backstory`, stocks du `Populator` au peuplement), une seule fois.

## Une vie avant le joueur, suite : dettes, amis, rivaux, accueil (décembre 2026)

| # | Demande | État |
|---|---------|------|
| 1 | Dettes de départ : un habitant modeste sur quatre doit 6 à 30 pièces au marchand, au forgeron ou à l'aubergiste (jamais à son rival). Chaque jour il rembourse une petite échéance (2 pièces au plus, s'il lui reste plus de 16 pièces pour vivre), de sa bourse à celle du créancier. À sa mort, le créancier est payé sur l'héritage avant les héritiers ; si le créancier disparaît, la dette s'éteint. Une dette n'est qu'une promesse : aucun argent n'est créé | fait, compilé |
| 2 | Rivaux : deux artisans du même métier qui ne s'entendent pas (deux marchands, deux forgerons…), ou deux voisins brouillés. Ils ne se rapprochent jamais, ne s'épousent pas, et on n'achète chez son rival qu'en dernier recours | fait, compilé |
| 3 | Amis : chacun a un ou deux vrais amis parmi ceux avec qui il s'entend le mieux (amitié forte dès le départ) | fait, compilé |
| 4 | Réputation initiale : chaque ville a un accueil hérité de son passé (villes et ports +8 à +20, abbayes +5 à +15, bourg 0 à +10, villages et mines −8 à +8, châteaux −15 à 0). C'est la réputation de départ de tout joueur qui arrive | fait, compilé |

La fiche d'un habitant montre son rival et sa dette. Code : `population/Backstory.java`, `social/Debts.java`.

# Suivi : l'histoire de la ville avant le jour 1 (décembre 2026)

À la génération, une ville de PNJ avait des habitants mais pas de passé : pas d'enfants, pas de morts, pas de
familles au-delà des couples, un cimetière vide. Désormais, au peuplement, `population/Chronicle.java` rejoue à
grands traits les années d'avant (appelé par `Backstory.settle`).

| # | Ce qui manquait | Ce qui est simulé | État |
|---|-----------------|-------------------|------|
| 1 | Couples sans histoire | Chaque couple est marié depuis N ans (après ses 18-28 ans), noté dans la fiche et la chronique | fait, compilé |
| 2 | Aucun enfant au départ | Les jeunes couples ont 0 à 3 enfants (vrais PNJ, nés après le mariage, mère entre 18 et 42 ans), qui dorment chez leurs parents. Pas de bourse à eux, et le garde-manger est rempli selon les bouches, enfants compris | fait, compilé |
| 3 | Familles réduites aux couples | Les adultes du même nom sont frères et sœurs ; le plus âgé du nom (vieux mari, veuve, veuf) est leur parent si les âges collent ; sinon leurs parents sont morts | fait, compilé |
| 4 | Pas de morts avant le joueur | Fiches de morts (parents, conjoints des veufs, enfants perdus en bas âge) : dates de naissance et de décès cohérentes avec les âges des vivants, vieillesse quand la vie était finie, sinon fièvre, flux, accident, blessures, guerre ; une épidémie dont la ville se souvient | fait, compilé |
| 5 | Cimetière vide | Chaque mort d'avant a sa tombe, en rangées, du plus ancien au plus récent, avec « il y a N ans » gravé. Pas de place : la tombe a disparu sous l'herbe | fait, compilé |
| 6 | Bourses sans origine | Héritages justifiés : une part de la bourse d'un orphelin ou d'un veuf vient du mort (on n'ajoute rien, on dit d'où vient l'argent) ; le fils qui a le métier de son père « a repris le métier » | fait, compilé |
| 7 | Aucune rancune | 1 à 3 brouilles entre familles (héritage, champ, mouton, fiançailles, rixe) : plus d'affinité entre elles, plus de mariage, elles ne se fréquentent pas | fait, compilé |
| 8 | Bâtiments sans date | Fondation par la plus vieille famille, maisons, église, cimetière (après le premier mort), château, taverne… datés dans la chronique | fait, compilé |

À voir en jeu : `/colonie chronique` près d'une ville (la chronique), la fiche d'un habitant (sa vie d'avant), les
tombes du cimetière. Les « années » sont celles des PNJ (leur échelle d'âge). Seules créations : les pierres
tombales des anciens, comptées dans la dot de départ du monde comme les maisons.

# Suivi : premier build et premier test en jeu des PR 15 à 21 (décembre 2026)

Les PR 15 à 21 avaient été fusionnées sans compiler (Forge introuvable dans l'environnement). Build : il faut un
JDK 21 (le jeu), un JDK 25 (l'outil Mavenizer de ForgeGradle 7) et un JDK 8 (les correspondances officielles),
visibles de Gradle (par exemple liés dans `~/.gradle/jdks`). Test : `tools/test_server.sh` (monde plat neuf, puis
monde normal neuf) et `tools/test_client.sh` (client qui rejoint le serveur, chat lu dans `run/client/logs`).

| # | Ce qui était cassé | Correction | État |
|---|--------------------|------------|------|
| 1 | Compilation : `RenderLevelStageEvent#getPoseStack` rend une matrice en Forge 52 (hologramme) ; variable `d` déclarée deux fois dans `/colonie epidemie` | Pile de rendu reconstruite depuis la matrice ; variable renommée | fait, testé |
| 2 | Une partie des habitants (jusqu'à 1 sur 6) n'avait ni passé, ni outils, ni coffre, ni bourse de rang : `Backstory` les cherchait dans le monde, où les PNJ nés dans un chunk aux entités pas encore accessibles sont invisibles | Le peuplement transmet la liste exacte des habitants qu'il vient de créer | fait, testé (30 habitants sur 30) |
| 3 | Aucun rival en pratique : la compatibilité vaut de 0,3 à 1, les seuils (0,5 entre concurrents, 0,25 entre voisins) ne se déclenchaient presque jamais | Seuils 0,62 et 0,45 (voisins : une fois sur trois) : 0 à 4 rivaux par ville | fait, testé |
| 4 | Dettes de départ remboursées en entier dès le premier jour (un tiers de l'épargne par jour) : le joueur ne les voyait jamais | Échéance de 2 pièces par jour au plus | fait, testé |
| 5 | Aucun apprenti au jour 1 (tirage à 10 % par jour seulement) | Au peuplement, un maître sur deux a déjà son apprenti, avec quelques années d'atelier (savoir-faire seulement, rien n'est créé) | fait, testé (2 à 4 par ville) |
| 6 | Un garde (ou un fermier) pouvait devenir l'apprenti d'un cuisinier | On ne prend en apprentissage que quelqu'un sans métier ou du même métier ; celui qui change de métier quitte l'atelier | fait, compilé |
| 7 | Un fermier pouvait savoir mieux la magie ou la forge que son métier | Au peuplement, les autres savoirs restent sous celui du métier | fait, testé |
| 8 | Fiche : « Une part de sa bourse vient de 7 : Bertrand pièces héritées » ; chronique « Il y a 1 ans » | Ordre des arguments ; « Il y a un an » | fait, testé |
| 9 | `/colonie pnj … info` ne montrait pas l'apprentissage (la fiche du clic droit, si) | Lignes d'apprentissage ajoutées | fait, compilé |

Vérifié en jeu : démarrage sans exception sur monde plat et normal ; PNJ qui bougent dès que leur ville est chargée
(garde, champ, atelier, dépôt) ; outils usés par métier (hache, pioche, houe, épée et brigandine) ; échoppes,
fours et forges garnis au départ ; `/colonie chronique` (fondation, constructions, morts, épidémie passée,
brouilles, mariages, naissances) ; dettes et héritages sur les fiches. Le passé d'une ville prend moins d'une
demi-seconde.

À surveiller : le bourg de départ manque souvent de place pour son cimetière (et quelques ateliers) ; les morts
d'avant sont alors « enterrés à la paroisse voisine » et il n'y a pas de tombes. « mort de la fièvre » ne s'accorde
pas au féminin. Le tracé des routes au premier démarrage provoque un « Can't keep up » de quelques secondes.

# Suivi : les quatre points « à surveiller » (décembre 2026, non compilé)

| # | Point | Cause trouvée | Correction |
|---|-------|---------------|------------|
| 1 | Pas de cimetière dans le bourg de départ, donc pas de tombes pour les morts d'avant | Le cimetière (11 × 11) était le dernier bâtiment de la liste : après 9 à 12 maisons, l'enceinte était pleine | Posé juste après l'église ; s'il ne trouve toujours pas de place, pente un peu plus forte, puis hors les murs au bord de la route d'une porte. Les tombes vont d'abord dans l'enclos, sur l'herbe (ni l'allée, ni le muret, ni la rue) |
| 2 | Coffres du guérisseur et de l'artisan vides en une minute | Pas une fuite (tout est payé, rien ne disparaît), mais un mauvais usage : dans un bourg sans échoppe, chacun achète au coffre de n'importe quel habitant. Tous ceux qui cherchaient un coffre, un établi ou un manche d'outil achetaient les planches et bâtons de l'artisan ; ceux qui avaient faim, et le guérisseur lui-même, mangeaient ses baies (le remède du flux) | Réserve du métier, jamais vendue : l'artisan garde 16 planches, 8 bâtons, 4 lingots, pépites et ficelles (au-delà, il vend) ; le guérisseur garde toutes ses herbes (il les vend en soignant). Personne ne mange un remède du guérisseur. Le marchand, lui, vend tout |
| 3 | « mort de la fièvre » pour une femme | Une seule forme par cause | Clés « .f » (« morte de la fièvre », « morte au combat »…), choisies à l'affichage : annonce, épitaphe (la tombe retient le genre), chronique, fiches des veufs et orphelins ; aussi « est tombée malade », « est guérie », « la première malade » |
| 4 | Gel de quelques secondes au premier démarrage, pendant le tracé des routes | Chaque route lançait sa recherche de chemin en même temps dans le réservoir commun de Java : des centaines de milliers de sondages du relief prenaient tous les cœurs au serveur ; et les chunks demandés devant la route « tournaient » (9 par ticket) | Un seul fil de basse priorité calcule les routes l'une après l'autre ; les chunks de la route sont seulement chargés (ticket de distance 0), sans faire tourner mobs et blocs |

Rien n'a pu être compilé dans cette session : `maven.minecraftforge.net` est bloqué par le réseau de l'environnement.

# Suivi : de vraies échoppes dans les villes (décembre 2026, non compilé)

| Demande | État | Où |
|---|---|---|
| Un vrai bâtiment de boutique pour chaque marchand | Fait : boutique sur rue 7×7, comptoir ouvert sous un auvent rayé, un seul coffre (celui de la marchandise) sur le comptoir, tonneaux et lutrin en décor, lit dans l'arrière-boutique | `build/Buildings.shop` (aussi pour toute commande d'atelier de marchand à la guilde des bâtisseurs) |
| Des échoppes dans les villes et le bourg | Fait : bourg de départ 2, ville 3 (en plus des étals de la place), village 1, port 1, mine 1. Un marchand naît derrière chaque comptoir | `world/SettlementJob` (files de bâtiments) |
| Le marchand vend son stock réel | Fait : le coffre du comptoir devient son coffre d'échoppe (le plus proche de son bloc de métier), panneau du métier côté rue, quatre plus belles pièces posées dessus | `population/Backstory.workshop`, `colony/TownLife.stallSign` |
| Rien ne se crée, rien ne se perd | Le stock de départ reste la dot du monde ; un marchand qui obtient une échoppe plus tard y déménage tout son ancien coffre, objet par objet (ce qui ne tient pas reste dans l'ancien coffre, qu'il garde) | `social/Shops.moveIn` |

À vérifier en jeu : orientation du panneau sur les échoppes tournées, accès au comptoir depuis la rue, villes déjà générées (les marchands y gardent leur coffre tant qu'aucune échoppe n'est bâtie).

# Suivi : le bûcheron (24 décembre 2026, testé sur serveur)

| Demande | État | Où |
|---|---|---|
| Il coupe tout l'arbre d'un coup | Fait : une bûche à la fois, du haut vers le pied, avec les fissures visibles ; 3 s par bûche à la hache (divisé par son efficacité), trois fois plus à mains nues. Un arbre entamé est repris plus tard, même après un redémarrage | `ai/actions/ChopTreeAction` |
| Les arbres repoussent trop vite | Fait : pousse naturelle 6 fois plus lente (environ 1 h 35 de jeu au lieu de 16 min), réglable avec `lenteurArbres` ; la poudre d'os n'est pas ralentie | `mixin/SaplingBlockMixin`, `core/ColonieConfig` |
| Il casse les chantiers du bâtisseur | Fait : aucun arbre coupé ni planté dans l'emprise d'un chantier (en cours ou placé, avec sa palissade), ni aucun tronc qui touche une construction | `construction/Guild.sites`, `ai/actions/ChopTreeAction`, `ai/actions/PlantSaplingsAction` |
| Interface à l'établi (désherber, raser, replanter) | Fait, voir « La table de métier » plus bas | `colony/block/WorkTableMenu` |

# Suivi : les bandits attaquent (24 décembre 2026, testé sur serveur avec un joueur connecté)

| Demande | État | Où |
|---|---|---|
| On ne voit jamais de bandits | Corrigé : les camps étaient tirés au hasard sur toute la carte, alors que seules les villes déjà visitées ont des habitants à recruter, donc aucun clan ne se formait. Le camp est maintenant placé à portée d'une ville peuplée, et la première bande se forme dès le premier matin. Pas plus de bandes que de villes peuplées | `world/Bandits.campSpot`, `daily` |
| Embuscades contre le joueur | Fait : à moins de 350 blocs d'un camp et hors des villes, 2 à 4 brigands (selon l'armure) sortent du bois, après deux minutes en moyenne ; 20 minutes de répit ensuite. Jamais en paisible, en créatif, ni contre un brigand | `world/Bandits.holdUp` |
| Embuscades contre les caravanes | Étendu : aussi sur la route, à 350 blocs du camp, et plus seulement juste à côté | `world/Bandits.lookForCaravans` |
| Attaques de villes | Dès 6 brigands (au lieu de 8), de préférence la ville où se trouve un joueur | `world/Bandits.target` |

Test : `/colonie bandits <n°> detrousser` lance une embuscade contre soi, `/colonie bandits <n°> attaque` une attaque de ville.

# Suivi : à chacun sa spécialité (24 décembre 2026)

| Demande de Nathan | Ce qui est fait | Où |
|---|---|---|
| Le panneau dit le métier, plus « Échoppe de Isodore » | « Forgeron », « Cuisinier », « Artisan », « Épicier », « Marchand de bois »… et ce qu'on y vend ; les anciens panneaux sont réécrits au passage du marchand. Un artisan n'a son panneau que s'il a un atelier (pas d'échoppe de plus dans les rues). Le nom au-dessus du marchand dit aussi sa spécialité | `colony/TownLife.stallSign`, `social/Trades.title` |
| Chacun ne vend que sa spécialité | Forgeron : outils, armes, armures, métal. Cuisinier : pain et plats. Artisan : objets fabriqués. Les marchands se partagent le reste : un seul fait tout le reste, deux : épicier et marchand de matériaux, trois : épicier, bois, pierre. S'il manque un artisan (pas de forgeron au village), le marchand le plus proche de ce commerce le remplace | `social/Trades` |
| Le joueur | La fiche du forgeron, du cuisinier et de l'artisan permet d'acheter et de vendre comme celle du marchand. Pour un objet d'un autre commerce, elle dit chez qui aller, avec sa position | `social/Commerce` |
| Rien ne se crée, rien ne se perd | Ce qu'un habitant a hors de sa spécialité, il le porte à l'échoppe qui en fait commerce, qui le lui achète ; si elle ne peut pas payer (ou si un marchand déborde), au grenier de l'hôtel de ville, payé par le trésor, d'où partent les caravanes. En dernier recours, un habitant peut en acheter à l'arrière-boutique ; jamais le joueur | `ai/actions/ResellAction`, `ai/WorkSite.findSeller` |
| Impôt | L'artisan qui vend lui-même paie l'impôt de la ville sur sa vente, comme tout producteur | `social/Trades.cash` |
| La table de métier | L'artisan qui a son atelier vend depuis sa table de métier : le panneau est posé dessus. Celui qui n'a qu'un coffre près de son poste a aussi son panneau, sauf si une autre échoppe en a déjà un à 4 blocs | `colony/TownLife.stallSign` |
| Vu en essai : le pain ne circulait pas | Corrigé : le cuisinier gardait sur lui toute une pile de pain (jusqu'à 64) au lieu de la mettre en vente, et le paysan toutes ses carottes. Chacun ne garde plus que 6 bouchées (2 pour le cuisinier), le paysan 24 carottes à replanter | `ai/actions/DepositAction.spare` |

Test sur serveur : `/colonie echoppes` (opérateur) liste chaque échoppe de la ville, ce qu'elle vend et ce qu'elle garde en réserve.

# Suivi : le menu de l'hôtel de ville (24 décembre 2026, testé sur serveur avec un joueur connecté)

| Demande | État | Où |
|---|---|---|
| Un menu au clic sur l'hôtel de ville pour voir les requêtes, au lieu du chat | Fait : clic droit = la liste (matériaux du chantier et des réparations, outils, bâtiments demandés, ordres sans place, rêves), avec Donner, Accepter, Refuser ; camp = ce qu'il manque pour fonder | `colony/HallMenu`, `client/HallScreen` |
| Plus de requêtes dans le chat | Fait : un court rappel au-dessus de la barre d'objets, une fois par minute au plus | `colony/HallMenu.ping` |
| Le coffre de la ville | Bouton « Ouvrir le grenier », ou accroupi + clic droit mains vides | `colony/block/TownHallBlock` |

# Suivi : la table de métier (24 décembre 2026, testé sur serveur avec un joueur connecté)

| Demande | État | Où |
|---|---|---|
| Plus de coffre et d'établi séparés | Fait : la hutte (sauf l'échoppe du marchand) est l'établi et le rangement de l'ouvrier, 54 cases. L'ancien coffre y est vidé objet par objet, seulement si tout tient, puis rangé ; un coffre double, une boutique de joueur ou un étal reste en place | `colony/block/WorkTableBlockEntity`, `ai/WorkTable.settle` |
| Une interface | Fait : stock, activité, outil, matériau qui manque ; boutons Replanter / Raser (bûcheron), Plans (bâtisseur), Fiche. Seul le seigneur change les consignes | `colony/block/WorkTableMenu`, `client/WorkTableScreen` |
| Raser ou replanter | Fait : en mode raser, il ne replante pas et arrache pousses et herbes à 24 blocs autour de sa hutte | `ai/actions/ClearLandAction` |
| Chacun fabrique sa table et ses outils | Fait dans les colonies de joueurs, avec les matières de l'hôtel de ville (gratuites pour la table), des habitants, ou un arbre coupé soi-même. Pas pour le marchand, le garde et l'ingénieur | `ai/WorkTable.placeOwn`, `ai/actions/ObtainAction` |
| Le bâtisseur manque de planches alors qu'il y en a | Corrigé : dès qu'une échoppe existait, il ne regardait plus ni le grenier ni les habitants ; la recette choisie pouvait être introuvable (bâtons de bambou) ; un sac plein l'empêchait de se servir. Il ne réclame qu'après une minute de recherche | `ai/CraftPlanner`, `ai/WorkSite.lastResort`, `construction/BuildAction` |
| Vu en essai | Corrigé : le bâtisseur mourait étouffé dans le mur qu'il posait ; un habitant affamé ne mangeait pas le pain du grenier quand l'échoppe était vide | `npc/ColonistEntity.stepOut`, `ai/actions/EatAction` |

Limites : la recette d'une table demande un outil de pierre (il faut donc un peu de pierre) ; l'artisan a besoin de fer
et l'éleveur de foin et d'une laisse ; le four du forgeron reste un bloc à part ; dans les villes de PNJ, un ouvrier sans
atelier garde un coffre.

# Suivi : la ville de départ perdait ses habitants (25 décembre 2026, testé sur serveur)

| Cause trouvée | Correction | Où |
|---|---|---|
| Les brigands se servaient en ville : la première bande prenait 4 ou 5 habitants le premier matin, puis presque un par jour | La première bande fait partie du peuplement de départ du monde (elle vit dans les bois, personne ne quitte la ville). Ensuite, une recrue est toujours un habitant sans atelier ni conjoint, pris seulement si la ville garde les neuf dixièmes de sa population de départ : ce sont les naissances et les nouveaux venus qui font les recrues | `world/Bandits.found`, `world/Wanderers.surplus`, `ColonyData.Colony.settlers` |
| Chutes mortelles : un habitant coincé se hissait sur une barrière, passait la rambarde et tombait de la tour, toujours au même endroit | Il ne se hisse plus que sur un vrai sol (ni barrière, ni muret, ni trappe, ni feuillage) ; il ne grimpe plus sur un toit pour ramasser un objet et l'oublie trois minutes s'il est hors d'atteinte | `ai/Action.footing`, `ai/actions/GatherItemsAction` |
| La nuit, près d'un joueur, les monstres naissaient en pleine ville (15 zombies près de l'hôtel de ville) : 5 gardes sur 6 tués dès la première nuit | Aucun monstre ne naît plus dans une ville de PNJ ni au pied de ses portes ; il peut y entrer à pied, et les grottes restent dangereuses. Les colonies des joueurs suivent les règles du jeu. Un garde ne court plus après un monstre lointain, laisse les creepers tranquilles et se replie quand il est gravement blessé | `npc/NpcEvents.onSpawn`, `npc/ColonistEntity.threatens` |
| Les petites blessures ne guérissaient jamais et finissaient par tuer | Un point de vie par minute, s'il mange à sa faim et n'est pas malade | `npc/ColonistEntity.maintain` |

Essai final : quatre jours avec un joueur connecté dans la ville de départ, et trois à six jours sans joueur sur quatre
autres mondes (avant la correction des monstres, qui ne joue qu'avec un joueur).

Dans le journal du serveur, « à terre » donne maintenant l'endroit : utile pour repérer un piège.

# Suivi : la moitié de la ville avait faim au 4e jour (25 décembre 2026)

Chaque habitant mangeait l'équivalent de quatre pains par jour, soit environ 380 blés pour 32 personnes, alors que la ville
n'a qu'une centaine de cultures : les réserves de départ duraient trois jours, puis plus rien. La faim avance maintenant
quatre fois moins vite, un pain par personne et par jour (`npc/ColonistEntity.FOOD_PER_MINUTE`).
Essai : six jours sans joueur (1 affamé sur 34, contre 33 sur 34 avant), puis trois jours avec un joueur connecté (0 à 2 affamés).

# Suivi : de vraies échoppes d'échange (30 décembre 2026)

| Demande de Nathan | État | Où |
| --- | --- | --- |
| Un bloc d'échange en 3D : on clique dessus au lieu de cliquer sur le marchand ou d'ouvrir son coffre | Fait, testé en jeu : la **balance de marchand**, posée sur un tonneau du comptoir, ouvre un écran « À vendre à l'échoppe » / « Ce que vous pouvez vendre ». Le panneau (et, dans les villes, le coffre) ouvre le même écran ; accroupi, le coffre s'ouvre et se servir reste un vol. Le marchand peut être absent. La fiche du marchand mène à son comptoir | `colony/block/TradeCounterBlock`, `social/TradeMenu`, `social/Commerce`, `client/TradeScreen` |
| Pas d'échoppe sans le modèle de la photo | Fait, testé en jeu : coffre simple entre deux tonneaux, balance sur l'un d'eux, auvent rouge-blanc-rouge-blanc-rouge devant et trois blocs plus haut, places libres devant et derrière. S'il manque quelque chose, l'échoppe ferme (plus de panneau, plus de vente) et la hutte ou la balance dit quoi | `social/Shops.check`, `build/Buildings.counter` et `awning` (les deux vont ensemble) |
| Pas trois échoppes en trois centimètres | Fait : 7 blocs au moins entre deux comptoirs ouverts, 11 entre deux boutiques bâties ; les 4 étals décoratifs des places sont supprimés ; un marchand ne pose plus de coffre n'importe où ; pas plus de marchands que d'échoppes | `Shops.crowded`, `SettlementJob.tryPlace`, `TownLife.want` |
| Tout le monde peut avoir une échoppe | Forgeron, cuisinier et artisan ont le même comptoir en façade de leur atelier : leur table de métier y tient lieu de coffre | `Buildings.workshop` |
| De vraies échoppes dans la cathédrale | **Retirées à la demande de Nathan** : voir « la place du marché » plus bas ; trois dans le village fait à la main | `world/TownStalls` |
| Habitants entassés dans la cathédrale (vu en essai) | L'hôtel de ville était posé sur le toit de la cathédrale, ses habitants vivaient autour : il est maintenant à hauteur de rue | `SettlementJob.findHallSpot` |

Recette de la balance : bâton, lingot de fer, bâton, sur trois planches. Les villes déjà bâties des anciens mondes gardent
leurs boutiques (remises au modèle si le comptoir est là) ; la cathédrale demande un nouveau monde.

Marchands ruinés (même jour) : après trois journées, le marchand de matériaux n'avait plus une pièce et plus de 200 blocs de
terre. Un marchand achète maintenant aux habitants, de chaque chose, au plus 16 blocs de terre, sable ou gravier, 64 autres
marchandises, 192 vivres, stock compris ; et il garde 24 pièces en bourse, sauf pour les vivres (`Trades.wants`, `Trades.stock`,
tournées de l'âne comprises). Le refusé va au grenier, payé par le trésor, comme avant. Le joueur n'a pas cette limite.
Essai : trois journées, marchands à 100 et 148 pièces, aucun affamé ; 128 blocs de terre donnés au forgeron, 16 achetés par
le marchand, le reste au grenier.

# Suivi : terrain de départ, routes et pancartes (30/12/2026)

| Fonction | État |
|---|---|
| Terrain propre : rien ne tombe par terre pendant un chantier du monde (`LandCare.quietly`), les bassins entaillés sont refermés, les morceaux d'arbres qui flottent sont enlevés | fait, testé sur serveur |
| Rues de village en pente douce (trous comblés), arrêtées au pied d'une falaise ; échelles des portes du bourg contre les tours et non dans le vide | fait, testé sur serveur |
| Réseau complet (`RoadNetwork`) : bourg, villes, villages, ports, mines, châteaux, abbayes ; les nouvelles routes suivent les anciennes quand elles peuvent | fait, testé sur serveur |
| Chaussée sans marche brutale (`RoadProfile`) : déblais, remblais, ponts sur l'eau et les ravins ; le bout de route recouvert par un lieu bâti ensuite est refait (`roadRepairs`) | fait, testé sur serveur |
| Pancartes (`SignPosts`, plan `tools/plans/pancarte.yaml`) : place de chaque lieu, sorties, embranchements, tous les 250 blocs ; flèche, nom, distance, capitale | fait, testé sur serveur |
| Anciens mondes : routes refaites sur leur tracé, embranchements et pancartes ajoutés au premier démarrage (`WorldPlan.ROADS_VERSION`) | fait, testé sur serveur |

## Une maison pour chacun (30/12/2026)

| Demande | État | Où |
|---|---|---|
| Pas plus d'habitants que de maisons | Fait, testé sur serveur : un foyer par maison, un lit par personne ; naissances, voyageurs et recrues seulement si un logement est libre | `Households.roomForChild`, `Households.vacancy`, `PopulationService` |
| Plus d'énormes maisons vides | Fait : les trois maisons géantes du bourg sont supprimées ; dans les villes faites à la main, on repère les maisons et on meuble des pièces s'il en manque | `SettlementJob`, `world/Lodgings` |
| Des coffres de partout | Fait : 13 coffres dans le bourg au lieu de 90 environ, un garde-manger par maison | `Buildings`, `world/Lodgings`, `WorkSite.homeSpot` |
| Les SDF dans les coins des murs et des murailles | Fait, testé avec 21 sans-abri forcés : tous au pied des remparts ou dans un angle, chacun sa place | `population/Corners` |

Il faut un nouveau monde. Les grandes villes gardent des maisons libres pour pouvoir grandir.

# Suivi : deux vraies guildes (30 décembre 2026)

| Demande de Nathan | État | Où |
| --- | --- | --- |
| Refaire la guilde des aventuriers, façon anime | Fait, vu en jeu : grande salle ouverte jusqu'au toit, comptoir d'accueil, mur des contrats, cheminée et trophées, tables et chopes, coin des armes, galerie et dortoir à l'étage ; le maître et quatre aventuriers (épéiste, archer, mage, prêtre) y vivent | `build/GuildHalls.adventurers`, `NpcRole.ADVENTURER` |
| Refaire la guilde des marchands | Fait, vu en jeu : haute salle, rayonnages de marchandises, tables de négociation, bureau de change, logement du maître à l'étage. Aucune échoppe dedans (elles vont au marché) | `build/GuildHalls.merchants` |
| De nouveaux blocs 3D | Fait : tableau des contrats, sonnette, râtelier d'armes, chopes, lustre, piles de pièces, deux enseignes, trophée, caisse de marchandises (avec recettes) | `core/Reg`, `tools/gen_block_models.py` |
| Prendre un contrat au tableau | Fait, testé en jeu : clic droit sur le tableau ou la sonnette, la fiche du maître s'ouvre (adhérer, contrats, examen de rang), même s'il est à l'autre bout de la salle | `colony/block/GuildDecorBlock` |

Les deux guildes ont leur terrain réservé dans la ville ronde (avenue de l'ouest) et dans le bourg : `world/Templates.guildPlots`.
Il faut un nouveau monde pour les voir.

# Suivi : la place du marché, la cathédrale aux prêtres (30 décembre 2026)

| Demande de Nathan | État | Où |
| --- | --- | --- |
| Pas d'échoppes dans la cathédrale : « Cathédrale égale prêtre » | Fait, vu en jeu : plus une échoppe dedans, et l'hôtel de ville ne s'installe plus dans ses chapelles ; après deux jours, seuls le pape et trois prêtres s'y trouvent | `TownStalls`, `TownLayout`, `Colony.cathedral` |
| Une place centrale avec un marché | Fait, vu en jeu : place dallée devant la façade (fontaine, bancs, arbres, lampadaires), huit échoppes en deux rangs face à face, allée libre de la porte du nord à la cathédrale, reculée de 25 blocs au sud | `tools/expand_ring_city.py` (`market_square`), `Templates.RING_CITY_MARKET` |

Personne d'autre que les vendeurs n'y pose de coffre ni n'y travaille, et les mineurs n'y creusent pas (`WorkSite.openGround`,
`Colony.market`). Plantage corrigé : un lit de PNJ cassé arrêtait le serveur (« POI never registered », `PopulationService.freeBed`).
Il faut un nouveau monde pour voir la place.

# Suivi : les prêts et la banque (30 décembre 2026)

| Demande de Nathan | État | Où |
| --- | --- | --- |
| Le maire prête à l'agriculteur qui n'a pas assez d'argent | Fait : un fermier sous 12 pièces emprunte 30 pièces au trésor (5 % d'intérêts, 20 jours). Dans la colonie du joueur, la demande s'affiche au menu de l'hôtel de ville : prêter ou refuser | `social/Bank.apply`, `Bank.asks` |
| Une banque | Fait : villes et bourgs, ouverte avec un tiers du trésor. Les habitants prudents ou très riches y déposent, les intérêts sont partagés chaque semaine. Le joueur dépose, retire, emprunte (selon sa réputation) et rembourse auprès du maître marchand, ou du maire là où il n'y en a pas | `social/Bank`, écran `client/HallScreen` |
| Les marchands très riches empruntent | Fait : à partir de 160 pièces, pour fonder une compagnie de transport et acheter son carrosse (s'il y a un artisan pour le faire) ; un marchand ruiné emprunte pour regarnir son échoppe | `Bank.apply`, `transport/Coaches.need` |
| Les marchands riches prêtent | Fait : quand ni le maire ni la banque ne le peuvent | `Bank.borrow` |
| Acheter un terrain au maire | Seul le prêt est prêt : `Bank.finance(…, Purpose.LAND, prix)`. L'achat viendra avec les champs hors de la ville | `Bank.finance` |

Rien ne se crée : coffre + prêts en cours = part de la ville + comptes + intérêts à partager. Un mort rend d'abord ses
prêts ; un prêt jamais rendu est une perte pour le prêteur. Un joueur en retard perd 2 de réputation par jour.
Commandes de test (op) : `/colonie banque` et `/colonie banque terrain <prix>`. 

Le bâtiment (30 décembre, vu en jeu) : `tools/plans/banque.yaml`, dessiné avec l'outil de construction et installé par
`tools/batir.py tools/plans/banque.yaml --face nord --installer` (l'alerte « entrée bouchée » est fausse avec `--face nord` :
l'outil part toujours du sud). `BankHall` en lit les repères, `Templates.bankPlot` donne le terrain dans les deux grandes villes
(celui de la ville ronde est réservé par `tools/expand_ring_city.py`), et le bourg de départ la pose près de sa place.
Un banquier (`NpcRole.BANKER`) attend derrière le guichet ; un clic sur la sonnette ouvre la banque (`Bank.ring`).
S'il meurt, le plus doué des habitants en commerce le remplace (`TownLife.guildMasters`).
