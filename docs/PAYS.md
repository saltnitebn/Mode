# La Terre : les pays du monde

Type de monde **« La Terre (Colonie) »** à la création d'un monde. Carte de 16 384 blocs de côté, placée comme la vraie carte.
L'Europe et le Japon y sont agrandis (environ 110 blocs par degré), sinon une seule ville couvrirait un pays.
Les autres types de monde ne changent pas.

## Ajouter un pays
1. Ajouter une entrée dans `src/main/resources/data/colonie/terre/pays.json` (copier un pays existant) :
   - `iso` : code numérique ISO 3166 (Égypte 818, Inde 356, Chine 156, Mexique 484). La carte connaît déjà tous les pays ;
   - `terre` : les pays reliés à pied portent le même nom (`europe`…), ils auront des routes entre eux. Les autres commercent par la mer, de port à port ;
   - `biomes` : du plus sec au plus humide ; `montagne` et `cote` sont facultatifs ; `relief` : 0,35 = plat, 0 = vallonné, -0,4 = montagnes ;
   - `capitale` et lieux : vraies longitude et latitude. `roi` : un roi y vit. `culte` : le monument est réservé aux prêtres.
     `elargir` : pousse la côte de quelques dizaines de blocs quand la ville ne tient pas ;
   - `demande` : la phrase donnée à l'outil de construction pour la capitale ; `style` : celui des villages ;
   - `noms` : prénoms et noms de famille des habitants (sans cette partie : noms français).
2. `python3 tools/terre.py modeles <id> --apercu` bâtit la capitale et les villages avec l'outil (images dans `build/batir`).
3. Compiler, créer un monde « La Terre ». Le journal indique où chaque lieu a été posé et prévient s'il manque de place.

Si l'écart entre deux capitales est trop petit, agrandir la région dans `projection`, puis refaire la carte :
`python3 tools/terre.py carte --monde <dossier du paquet npm world-atlas> --jeu <server.jar 1.21.1>`.

## Comment ça marche
- `EarthMap` lit la carte (`monde.png` : distance à la côte et pays) et `pays.json`.
- `EarthDensity` donne continents, relief et climats au générateur du jeu ; `EarthBiomes` impose les biomes de chaque pays.
- `EarthPlanner` place chaque lieu au plus près de ses coordonnées. Ensuite tout passe par `Site` et `WorldPlan`, comme ailleurs.

Carte : Natural Earth (domaine public), paquet npm `world-atlas`.
