# PHASE CHARACTER 3D V1 : fighter_001

Rapport **intermédiaire**. Rien n'est noté « fait » sans avoir été vérifié.

| Étape | État |
|---|---|
| A. Environnement | ✅ vérifiée |
| B. Géométrie, matériaux, textures | ✅ vérifiée et validée |
| C. Squelette et skin weights | ✅ vérifiée sur 10 poses, **en attente de validation visuelle** |
| D. Hitboxes / hurtboxes | ⛔ pas commencée |
| E. Déformations | ⛔ pas commencée (la densité du torse est prévue pour) |
| F. Export GLB final | ⛔ pas commencée (seul un GLB statique de test a été contrôlé) |

Images : `docs/etape_b_corps.jpg`, `docs/etape_b_visage.jpg` (rendus Blender), `docs/etape_b_godot_4_8.jpg` et `docs/etape_c_poses_godot_4_8.jpg` (Godot 4.8, renderer Mobile), `docs/etape_c_squelette.jpg`, `docs/etape_c_details.jpg`.

## Étape A : capacités vérifiées

| Élément | Résultat |
|---|---|
| Blender | 4.5.18 LTS, SHA-256 officiel vérifié, fonctionne sans écran |
| Godot | 4.8-stable, SHA-512 officiel vérifié |
| Chaîne Blender → GLB → Godot | testée sur un objet simple : squelette, skin, blend shape et matériau arrivent intacts |
| Rendu | logiciel uniquement (pas de GPU) : **aucune mesure de FPS représentative n'est possible ici** |
| Projet Ring 4 Fighters | **absent de ce dépôt** : l'intégration au jeu n'a pas pu être testée |

## Étape B : caractéristiques

| | Corps (peau, cheveux, yeux) | Short | Total |
|---|---|---|---|
| Triangles | 21 754 | 1 760 | **23 514** |
| Sommets (Blender) | 10 982 | 931 | 11 913 |
| Quads | 89 % | 100 % | |
| Matériaux | 1 | 1 | **2** |
| Textures (albedo, normal, ORM) | 3 × 2048² | 3 × 1024² | 6 |

- Taille : 1,80 m sans les cheveux, 1,808 m avec. Pieds à y = 0, regard vers +Z dans Godot.
- Pose de repos : A-pose.
- Torse 4 fois plus dense que la base (pour l'étape E), pieds allégés de moitié environ.
- LOD : Godot en génère automatiquement (6 ou 7 pour le corps, 4 pour le short).
- `REF_BodyFull` dans le `.blend` : corps complet masqué, réservé au transfert des poids. Ne pas l'exporter.

### Origine du modèle
La base n'est **pas modélisée de zéro** : c'est *Body Male - Realistic* du pack [Human Base Meshes](https://www.blender.org/download/demo-files/) de Blender Studio, licence **CC0** (usage commercial libre, sans attribution). MPFB/MakeHuman a été comparé et écarté : musculature trop lisse.

Ajouts propres à fighter_001 : musculature amplifiée et abdominaux retravaillés, V dorsal, cou, mâchoire, arcades, nez, paupières, coupe en dégradé, short complet, yeux, atlas UV et toutes les textures.

### Contrôles passés (`docs/etape_b_controles.json`)
- 0 arête non-manifold, 0 face dégénérée, 0 normale inversée, 0 sommet isolé.
- 0 % de chevauchement UV.
- 0 point de peau perçant le short sur 457 testés en pose de repos (en mouvement : voir étape C).
- Import Godot 4.8 : dimensions, 2 matériaux et 6 textures corrects.
- Pipeline complet relancé de zéro sans erreur (`scripts/build_all.sh`). Le résultat n'est pas identique au bit près d'un build à l'autre.
- `.blend` ouvert depuis un dossier déplacé : textures retrouvées.

## Étape C : squelette et skin weights

| | |
|---|---|
| Os | **57** (56 déformants + `Root`) |
| Influences par sommet | 4 maximum, 2,2 en moyenne, somme = 1 |
| Noms des os | profil humanoïde natif de Godot (`SkeletonProfileHumanoid`), sauf 4 os de torsion |
| Convention | Y le long de l'os, **+X = flexion** sur tous les os, à gauche comme à droite |

```
Root
└ Hips
  ├ Spine > Chest > UpperChest
  │  ├ Neck > Head
  │  └ Left/Right Shoulder > UpperArm (+ UpperArmTwist) > LowerArm (+ LowerArmTwist) > Hand
  │       └ Thumb, Index, Middle, Ring, Little : 3 os chacun
  └ Left/Right UpperLeg > LowerLeg > Foot > Toes
```
Le genou est l'articulation `LowerLeg` : il n'a pas d'os séparé. Absents du profil Godot : `LeftEye`, `RightEye`, `Jaw` (yeux et mâchoire suivent la tête).

### Os de torsion
Ils répartissent la rotation du bras pour que l'épaule et le poignet ne s'essorent pas. Ils ne s'animent pas à la main : dans Godot, un seul `CopyTransformModifier3D` (natif, sans plugin) les pilote. Réglages dans `scripts/11_godot_check_rig.gd`. Sans lui, l'écart atteint 60 mm dans les rotations extrêmes.

### Mesures sur 10 poses de combat (`docs/etape_c_controles.json`)

| Pose | Volume conservé | Étirement (99 % des arêtes sous) | Points de peau hors du short |
|---|---|---|---|
| Garde | 96,8 % | ×1,33 | 0 |
| Direct | 95,6 % | ×1,44 | 0 |
| Crochet | 97,3 % | ×1,41 | 0 |
| High kick | 99,0 % | ×1,34 | 2 (6 mm) |
| Genou | 94,3 % | ×1,54 | 2 (8 mm) |
| Accroupi profond | 92,7 % | ×1,48 | 9 (7 mm) |
| Bras levés | 102,5 % | ×1,83 | 0 |
| Corps plié | 92,7 % | ×1,38 | 0 |
| Torsion du buste | 99,8 % | ×1,27 | 0 |
| Tête percutée | 99,6 % | ×1,37 | 0 |

`09_pose_check.py` fait échouer le build si ces valeurs se dégradent.

### Contrôle dans Godot 4.8
Chaque sommet déformé par Godot a été comparé à sa position dans Blender, sur les 10 poses : **écart maximal 0,06 mm**.

⚠️ **Piège pour les futures animations** : l'optimiseur d'animations activé par défaut à l'import de Godot a déplacé des os jusqu'à 45 mm dans ce test. À désactiver ou resserrer (`optimizer/enabled`) pour les coups précis.

### Corrections apportées à l'étape B
- Cuisses prolongées sous le short (+104 triangles) : on voyait la coupe par l'ouverture sur un coup de genou.
- Relief et ombres neutralisés dans l'aisselle : capturés bras baissés, ils formaient une fausse déchirure bras levés.

## Performances
- **Mesurées sur Galaxy S24 : aucune.** À faire sur l'appareil, dans le jeu.
- **Estimées** : 4 combattants ≈ 94 000 triangles, 8 matériaux et 228 os, a priori confortable pour un S24. Mémoire vidéo ≈ 21 Mo par combattant en ASTC 4×4, contre ≈ 84 Mo sans compression.
- **À régler à l'étape F** : dans le test, Godot a importé les textures **sans compression**.

## Limites connues
- Cheveux peints et sculptés dans la surface : très bien à distance de combat, l'effet « casque » se devine en très gros plan.
- Lèvres légèrement entrouvertes. Une lumière sans ombres peut faire scintiller la commissure.
- Pas de cils en géométrie, pas de transluminescence de la peau.
- Dix poses fixes ont été testées, **pas des animations** : le mouvement continu reste à juger.
- Le reciblage d'une animation externe (Mixamo, mocap) n'a pas été testé, seule la conformité des noms l'est.
- Au pli du coude, du genou et de l'aine, la peau et le tissu s'interpénètrent en flexion forte (contact interne, peu visible).
- Accroupi à fond ou genou haut, le volume baisse de 6 à 7 % : l'étape E pourra le compenser.
- Le tissu du short suit les os, il ne flotte pas.
- La simulation de tissu a été essayée puis abandonnée (elle traversait le corps) : les plis sont sculptés.

## Fichiers
- `source/fighter_001.blend` : source éditable.
- `textures/` : 6 PNG.
- `scripts/` : pipeline. `BLENDER=/chemin/blender ./build_all.sh <dossier_travail>` (environ 3 min, étapes B et C). Les positions d'os sont dans `f001_skeleton.py`, les poses de test dans `f001_poses.py`.
- `docs/` : images et contrôles.
- Les dossiers `source/`, `scripts/` et `docs/` contiennent un `.gdignore` : Godot ne tentera pas de les importer.

Aucun fichier existant du dépôt n'a été modifié.
