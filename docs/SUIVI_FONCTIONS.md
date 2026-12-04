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
Commandes de test (op) : `/colonie activite` (ce que font les habitants), `/colonie plan` et `/colonie plan refaire`.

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

