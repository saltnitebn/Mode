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
| 11 | Charrette des marchands riches : achetée (ou commandée) à l'artisan de la ville, deux coffres (30 places) portés par l'âne et la mule de la charrette, un peu plus lente ; rendue au grenier si le marchand renonce ou meurt | fait, pas encore compilé ni testé en jeu |
| 12 | Objets « Roue de charrette » (bâtons, planches, pépite de fer → 2 roues) et « Charrette » (planches, coffre, 2 roues), craftables ; métier d'artisan (atelier : planches + roue) qui fabrique sur commande les objets du mod pour les habitants, un artisan par ville | fait, pas encore compilé ni testé en jeu |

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

Code : `colony/TownLife.java` (lieux de travail, grenier, maire), `world/GarrisonService.java` (garde des villages),
`world/TownLayout.java` (bâtiments, déménagement de l'hôtel de ville, panneaux), `world/TownEvents.java` (vie de tous les jours).
Commandes de test (op) : `/colonie activite` (ce que font les habitants), `/colonie plan` et `/colonie plan refaire`.
