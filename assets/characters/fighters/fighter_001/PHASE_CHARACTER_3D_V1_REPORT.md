# PHASE CHARACTER 3D V1 : fighter_001

Rien n'est noté « fait » sans avoir été vérifié.

| Étape | État |
|---|---|
| A. Environnement | ✅ vérifiée |
| B. Géométrie, matériaux, textures | ✅ vérifiée et validée |
| C. Squelette et skin weights | ✅ vérifiée sur 10 poses et validée |
| D. Hitboxes / hurtboxes | ✅ vérifiée sur les deux moteurs physiques et validée |
| E. Déformations | ✅ vérifiée, **en attente de validation visuelle** |
| F. Export GLB et scène Godot | ⚠️ fait et vérifié **dans un projet vide**. Intégration au jeu : pas faite, projet non accessible |

Images : `docs/etape_b_corps.jpg`, `docs/etape_b_visage.jpg` (rendus Blender), `docs/etape_b_godot_4_8.jpg` et `docs/etape_c_poses_godot_4_8.jpg` (Godot 4.8, renderer Mobile), `docs/etape_c_squelette.jpg`, `docs/etape_c_details.jpg`, `docs/etape_d_volumes_godot_4_8.jpg`, `docs/etape_e_reactions.jpg`, `docs/etape_e_muscles.jpg`, `docs/etape_e_tissus.jpg`. Vidéo : `docs/etape_e_attaques.mp4`.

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

## Étape D : hitboxes et hurtboxes

**21 hurtboxes** (reçoivent) et **10 hitboxes** (frappent), 35 capsules au total. « … » = `Left` ou `Right`.

| Hurtbox | Nom | Nombre | Capsules chacune | Os |
|---|---|---|---|---|
| Tête | `Hurt_Head` | 1 | 2 | `Head` |
| Cou | `Hurt_Neck` | 1 | 1 | `Neck` |
| Torse | `Hurt_Torso` | 1 | 3 | `UpperChest` |
| Abdomen | `Hurt_Abdomen` | 1 | 1 | `Spine` |
| Bassin | `Hurt_Pelvis` | 1 | 2 | `Hips` |
| Épaule | `Hurt_…Shoulder` | 2 | 1 | `…Shoulder` |
| Bras | `Hurt_…UpperArm` | 2 | 1 | `…UpperArm` |
| Avant-bras | `Hurt_…Forearm` | 2 | 1 | `…LowerArm` |
| Main | `Hurt_…Hand` | 2 | 1 | `…Hand` |
| Genou | `Hurt_…Knee` | 2 | 1 | `…LowerLeg` |
| Cuisse | `Hurt_…Thigh` | 2 | 1 | `…UpperLeg` |
| Tibia | `Hurt_…Shin` | 2 | 1 | `…LowerLeg` |
| Pied | `Hurt_…Foot` | 2 | 1 | `…Foot` |

| Hitbox | Nom | Nombre | Capsules chacune | Os |
|---|---|---|---|---|
| Poing | `Hit_…Fist` | 2 | 1 | `…Hand` |
| Coude et haut de l'avant-bras | `Hit_…Elbow` | 2 | 1 | `…LowerArm` |
| Genou | `Hit_…Knee` | 2 | 1 | `…LowerLeg` |
| Tibia | `Hit_…Shin` | 2 | 1 | `…LowerLeg` |
| Pied | `Hit_…Foot` | 2 | 1 | `…Foot` |

Les capsules sont calculées, pas placées à l'œil : ajustées à la peau sur la pose de repos et les 10 poses de combat à la fois, et rattachées à l'os qui donne la plus petite erreur. Les hitboxes ont 12 mm de marge.

### Utilisation dans Godot
1. Placer `fighter_001_volumes.tscn` comme **enfant direct du `Skeleton3D`**. Rien d'autre à brancher.
2. Allumer une hitbox pendant la frappe : `volumes.arm(&"RightFist")`, puis `volumes.disarm(&"RightFist")` ou `volumes.disarm_all()`.
3. Lire les zones adverses touchées : `volumes.contacts(&"RightFist")`. Chaque zone porte les métadonnées `zone` et `side`.
4. Rendre une zone intouchable : `volumes.set_vulnerable(&"Head", false)`.

Le script ne contient aucune règle de combat (ni dégâts, ni points de vie). Les couches physiques 10 (hurtbox) et 11 (hitbox) sont une **proposition**, à aligner sur celles du jeu.

### Vérifications (mêmes résultats avec GodotPhysics3D et Jolt)

| Contrôle | Résultat |
|---|---|
| Suivi des os, position vue par le moteur physique | écart max 0,003 mm |
| Hitboxes activables une par une | 10/10 |
| Hurtboxes touchables et désactivables une par une | 21/21 |
| Contacts avec soi-même ignorés par `contacts()` | oui |
| Peau couverte par les hurtboxes, à 10 mm près | 89,9 % à 94,9 % selon la pose |
| Volume dans le vide (au-delà de la peau) | 8 à 10 mm en moyenne, 61 mm au pire |
| Visage au-delà de la hurtbox | 14 mm au pire (menton) |
| Délai de détection après `arm()` | 1 tick physique (17 ms à 60 Hz) |
| Poing traversant la tête à 60 Hz | toujours détecté jusqu'à 20 m/s, 7 fois sur 8 à 25 m/s, 5 sur 8 à 30 m/s |

### À savoir pour le système de combat
- Une frappe touche souvent **plusieurs zones** à la fois (tête, cou et torse par exemple) : c'est au jeu de choisir laquelle compte.
- Au-delà de 20 m/s, ou pour une détection sans délai, interroger directement la physique avec `intersect_shape` (testé, réponse immédiate).
- Les tests ont été faits avec l'`AnimationPlayer` réglé sur le mode **Physics**. Ce réglage est recommandé, les autres modes n'ont pas été testés.
- Doigts tendus non couverts : la main est ajustée au poing fermé.
- Pas de hitbox de tête (coup de tête). Elle peut être ajoutée si le jeu en a besoin.

## Étape E : déformations physiques

Les tissus se déforment réellement, sommet par sommet : ce n'est pas un simple déplacement du squelette.

| Demande | Solution |
|---|---|
| Compression locale à l'impact | Creux au **point de contact réel**, dans la direction du coup, avec bourrelet et onde autour. 4 impacts simultanés maximum |
| Déformation musculaire contrôlée | 15 groupes musculaires, contraction automatique selon la pose ou commandée par `flex()` et `brace()` |
| Mouvement secondaire des muscles | Un ressort par groupe : inertie bornée à 7,5 mm sur un direct |
| Ventre et torse | Creux + buste qui se plie (ventre) ou recule (torse) |
| Tête et cou | Ressorts ajoutés à l'animation, avec butées. La hurtbox suit la tête |

Chaque sommet porte une **souplesse** (ventre 1,0 ; cuisse 0,75 ; pectoral 0,6 ; tibia 0,05) : le même coup creuse le ventre et presque pas le tibia. Voir `docs/etape_e_tissus.jpg`.

Méthode choisie : déformation dans le shader. Les blend shapes ont été écartés, car ils imposent de prévoir chaque impact à l'avance et pèsent en mémoire.

### Utilisation dans Godot
1. Placer un nœud `SkeletonModifier3D` avec le script `fighter_001_reaction.gd` comme **enfant direct du `Skeleton3D`**, avant le modificateur des os de torsion. Le matériau est remplacé tout seul par sa version déformable.
2. Quand le jeu décide qu'un coup porte : `reaction.impact(hurtbox, point, direction, force)`, force de 0 à 1.
3. `reaction.contact_point(hitbox, hurtbox)` estime le point de contact.
4. `reaction.brace(1.0)` gaine le corps (creux et recul réduits), `reaction.flex(&"LeftBiceps", 1.0)` contracte un muscle, `reaction.reset()` remet tout à zéro.
5. Réglages dans l'inspecteur : `dent_scale`, `jiggle_scale`, `recoil_scale`, `auto_flex`.

Aucune règle de combat dedans : ni dégâts, ni KO.

### Mesures à pleine force, en garde (`docs/etape_e_impacts.json`)

| Zone | Creux | Bourrelet |
|---|---|---|
| Ventre | 52,0 mm | 8,8 mm |
| Foie (flanc) | 44,2 mm | 10,4 mm |
| Pectoral | 25,2 mm | 5,6 mm |
| Côtes | 14,7 mm | 7,1 mm |
| Dos | 14,7 mm | 2,9 mm |
| Cuisse (low kick) | 28,6 mm | 6,5 mm |
| Hanche, à travers le short | 20,9 mm | 4,6 mm |
| Joue | 15,4 mm | 2,8 mm |
| Nez | 9,9 mm | 3,1 mm |
| Menton | 6,7 mm | 3,0 mm |
| Bras | 12,9 mm | 2,9 mm |
| Tibia | 1,8 mm | 0,5 mm |

| Contrôle | Résultat |
|---|---|
| Plis inversés, peau traversant le short | 0 sur les 24 impacts testés, 0 avec tous les muscles contractés |
| Shader comparé au modèle de calcul, pixel par pixel | écart moyen 0,013 mm |
| Image au repos, ancien et nouveau matériau | identiques (1 niveau sur 255 au pire) |
| Coup à la tête | 36° en 83 ms, calme après 0,7 s, retour exact |
| Coup au ventre | buste plié de 24°, calme après 0,6 s |
| Même recul à 30, 60 et 120 images par seconde | 28,7° / 28,9° / 29,0° |
| 60 coups en 1 seconde | stable, puis retour au calme |
| Volume rendu par la contraction | garde 96,8 → 99,6 %, accroupi 92,7 → 94,3 % |
| Renderers | Mobile (Vulkan) et Compatibility (OpenGL) : même résultat |
| Chaîne complète volumes + réactions | direct, crochet, genou et high kick détectés, l'adversaire réagit, pas l'attaquant |

### À savoir pour le système de combat
- **Direction du coup** : la relever pendant le mouvement (position actuelle moins précédente). Une fois le membre arrêté elle vaut zéro, et l'impact est ignoré.
- Plusieurs zones se touchent en quelques millisecondes : attendre 2 ticks puis choisir la plus importante évite de compter un torse au lieu d'une tête.
- Un coup à la jambe creuse la cuisse mais ne fait pas fléchir le genou ni trébucher : c'est le rôle d'une animation.

## Étape F : export et livraison

- `fighter_001.glb` (13 Mo) : corps, short, squelette, poids, matériaux et textures. Lisible dans Blender, Godot et les visionneuses 3D. Un GLB ne peut pas contenir les hitboxes ni les réactions.
- `fighter_001.tscn` : **la scène à utiliser dans le jeu**. Elle réunit le GLB, les réactions, les os de torsion et les volumes.
- `scripts/24_make_zip.sh` : fabrique un ZIP à décompresser à la racine d'un projet Godot, avec les textures déjà réglées pour Android. Mode d'emploi : `LISEZMOI.txt`.

Vérifié en décompressant ce ZIP dans un projet Godot 4.8 vide (`scripts/23_godot_check_final.gd`) :

| Contrôle | Résultat |
|---|---|
| Import | sans erreur |
| Hiérarchie, 57 os, skinning, 23 514 triangles | corrects |
| Matériaux | 2, avec couleur, normales, rugosité et occlusion |
| Échelle | 1,808 m avec les cheveux, pieds au sol |
| Volumes | 21 hurtboxes, 10 hitboxes |
| Os de torsion, réactions, indépendance de deux combattants | corrects |
| Textures Android | ASTC et ETC2 générées |

**Pas vérifié** : intégration dans Ring 4 Fighters (combat, IA, contrôles, couches physiques), export APK, exécution et FPS sur Galaxy S24.

## Performances
- **Mesurées sur Galaxy S24 : aucune.** À faire sur l'appareil, dans le jeu.
- **Estimées** : 4 combattants ≈ 94 000 triangles, 8 matériaux et 228 os, a priori confortable pour un S24. Les combattants issus du même modèle partagent leurs textures.
- **Volumes, mesurés sur le serveur de build (pas sur S24)**, 4 combattants animés, par tick physique : environ 0,05 ms au repos, 0,3 à 0,45 ms avec une frappe active chacun.
- **Réactions, mesurées sur le serveur de build** : 20 à 35 microsecondes de script par combattant et par image. Sans mouvement, aucune donnée n'est envoyée à la carte graphique.
- **Coût du shader sur la puce du S24 : non mesuré.** En rendu logiciel, l'écart avec le matériau standard reste dans le bruit de mesure (5,4 à 6,5 ms contre 6,0 ms), ce qui ne prouve rien pour un téléphone.
- Textures compressées pour Android dans le ZIP : **20 Mo mesurés** par modèle, contre 45 Mo sans compression.

## Limites connues
- Cheveux peints et sculptés dans la surface : très bien à distance de combat, l'effet « casque » se devine en très gros plan.
- Lèvres légèrement entrouvertes. Une lumière sans ombres peut faire scintiller la commissure.
- Pas de cils en géométrie, pas de transluminescence de la peau.
- Aucune vraie animation n'a été testée : la vidéo mélange deux poses fixes. Le mouvement continu reste à juger.
- La contraction musculaire est volontairement discrète (12,5 mm au plus sur le biceps).
- Le visage n'a pas d'expression : la joue s'écrase, mais il n'y a ni grimace ni ouverture de la bouche.
- Les corps se traversent encore : le membre qui frappe n'est pas arrêté par l'adversaire. C'est au jeu de le gérer.
- Le reciblage d'une animation externe (Mixamo, mocap) n'a pas été testé, seule la conformité des noms l'est.
- Au pli du coude, du genou et de l'aine, la peau et le tissu s'interpénètrent en flexion forte (contact interne, peu visible).
- Accroupi à fond, il manque encore environ 6 % de volume malgré la contraction des muscles.
- Le tissu du short suit les os, il ne flotte pas.
- La simulation de tissu a été essayée puis abandonnée (elle traversait le corps) : les plis sont sculptés.

## Fichiers
- `source/fighter_001.blend` : source éditable.
- `textures/` : 6 PNG.
- `fighter_001.glb`, `fighter_001.tscn`, `LISEZMOI.txt` : livrables.
- `fighter_001_volumes.tscn` et `.gd` : volumes prêts pour Godot. `fighter_001_volumes.json` : les mêmes données, brutes.
- `fighter_001_reaction.gd` : réactions. `fighter_001_skin.gdshader`, `_shorts.gdshader`, `_deform.gdshaderinc` : matériaux déformables. `fighter_001_tissue.gd` : données générées.
- `scripts/` : pipeline. `BLENDER=/chemin/blender ./build_all.sh <dossier_travail>` (environ 3 min 30, étapes B à E). Les positions d'os sont dans `f001_skeleton.py`, les poses de test dans `f001_poses.py`, la carte des tissus dans `f001_tissue.py`.
- `docs/` : images et contrôles.
- Les dossiers `source/`, `scripts/`, `textures/` et `docs/` contiennent un `.gdignore` : Godot ne tentera pas de les importer.

Aucun fichier existant du dépôt n'a été modifié.
