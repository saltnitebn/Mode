# Colonie – un mod façon MineColonies (NeoForge 1.21.1)

Fondez une colonie : posez un **Hôtel de ville**, construisez des **huttes** et regardez vos colons travailler.

## Jouer

1. **Hôtel de ville** (`BBB / BCB / PPP` : briques, coffre, planches). Il sert aussi de coffre de stockage (clic droit) et fait apparaître des colons toutes les ~20 s : `2 + nombre de huttes` colons maximum (20 au plus).
2. **Huttes** (`PPP / PTP / PPP` : planches + outil en pierre) à moins de **48 blocs** de l'hôtel de ville :
   - **Bûcheron** (hache) : abat les arbres naturels entiers dans 18 blocs, replante une pousse, rapporte le bois.
   - **Mineur** (pioche) : creuse un escalier dans la direction opposée à la face avant de la hutte (30 blocs de profondeur, puis une galerie de 40 blocs), récupère les minerais proches, s'arrête devant l'eau/la lave.
   - **Fermier** (houe) : récolte les cultures mûres et replante. Le joueur prépare la terre labourée et irriguée. Il démarre avec 8 graines de blé.
3. Un colon sans emploi rejoint la hutte libre la plus proche. Quand son sac est presque plein (ou qu'il n'a plus de travail), il va ranger ses ressources dans l'hôtel de ville.
4. Clic droit sur une hutte, un colon ou l'hôtel de ville : infos dans la barre d'action. Un **œuf d'apparition de colon** est dans l'onglet créatif « Colonie ».
5. Casser l'hôtel de ville dissout la colonie (les colons partent).

## Construire

```
gradle build          # jar dans build/libs/
gradle runClient      # lancer le jeu
gradle runServer      # serveur de test
```

Java 21 requis. Les textures et JSON de ressources sont générés par `tools/gen_textures.py` et `tools/gen_data.py` (modifiez-les puis relancez-les).

## Structure

- `Reg.java` : tous les enregistrements (blocs, objets, entité, onglet).
- `colony/ColonyData.java` : registre des hôtels de ville et huttes (SavedData, évite de scanner le monde).
- `block/` : `TownHallBlock(+Entity)`, `HutBlock`.
- `entity/ColonistEntity.java` : le colon (métier, sac, hutte assignée).
- `entity/WorkGoal.java` : l'IA de travail (recherche → déplacement → travail → rangement).

## Pistes pour la suite

Niveaux de bâtiments, besoins (nourriture, lit, nuit), schémas de construction (bâtisseur), cuisinier/forgeron, interface de gestion de la colonie, menaces et gardes, coût d'apparition des colons.
