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

Code : `player/Justice.java` (volé, receleur, amende, pèlerinage, prison), `player/Bounties.java` (primes, chasseurs).
Commandes de test (op) : `/colonie joueur <j> meurtre | chasseur | vole | receleurs | approcher <rôle|fence> | action <id|liste>`,
et pour tous : `/colonie prison payer`.

Remarque : dans le monde de test, les maîtres de la guilde marchande sont morts pendant des nuits (zombies)
et ne sont pas remplacés — comportement déjà présent avant ces ajouts, à regarder plus tard.
