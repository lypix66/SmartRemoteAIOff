# PHASE CHARACTER 3D V1 : fighter_001

Rapport **intermédiaire**. Rien n'est noté « fait » sans avoir été vérifié.

| Étape | État |
|---|---|
| A. Environnement | ✅ vérifiée |
| B. Géométrie, matériaux, textures | ✅ vérifiée, **en attente de validation visuelle** |
| C. Squelette et skin weights | ⛔ pas commencée |
| D. Hitboxes / hurtboxes | ⛔ pas commencée |
| E. Déformations | ⛔ pas commencée (la densité du torse est prévue pour) |
| F. Export GLB final | ⛔ pas commencée (seul un GLB statique de test a été contrôlé) |

Images : `docs/etape_b_corps.jpg`, `docs/etape_b_visage.jpg` (rendus Blender), `docs/etape_b_godot_4_8.jpg` (Godot 4.8, renderer Mobile).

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
| Triangles | 21 650 | 1 760 | **23 410** |
| Sommets (Blender) | 10 934 | 931 | 11 865 |
| Quads | 89 % | 100 % | |
| Matériaux | 1 | 1 | **2** |
| Textures (albedo, normal, ORM) | 3 × 2048² | 3 × 1024² | 6 |

- Taille : 1,80 m sans les cheveux, 1,808 m avec. Pieds à y = 0, regard vers +Z dans Godot.
- Pose de repos : A-pose.
- Torse 4 fois plus dense que la base (pour l'étape E), pieds allégés de moitié environ.
- LOD : Godot en génère automatiquement (6 pour le corps, 4 pour le short).
- `REF_BodyFull` dans le `.blend` : corps complet masqué, réservé au transfert des poids. Ne pas l'exporter.

### Origine du modèle
La base n'est **pas modélisée de zéro** : c'est *Body Male - Realistic* du pack [Human Base Meshes](https://www.blender.org/download/demo-files/) de Blender Studio, licence **CC0** (usage commercial libre, sans attribution). MPFB/MakeHuman a été comparé et écarté : musculature trop lisse.

Ajouts propres à fighter_001 : musculature amplifiée et abdominaux retravaillés, V dorsal, cou, mâchoire, arcades, nez, paupières, coupe en dégradé, short complet, yeux, atlas UV et toutes les textures.

### Contrôles passés (`docs/etape_b_controles.json`)
- 0 arête non-manifold, 0 face dégénérée, 0 normale inversée, 0 sommet isolé.
- 0 % de chevauchement UV.
- 0 point de peau perçant le short sur 357 testés, **en pose de repos seulement**.
- Import Godot 4.8 : dimensions, 2 matériaux et 6 textures corrects.
- Pipeline complet relancé de zéro sans erreur (`scripts/build_all.sh`). Le résultat n'est pas identique au bit près d'un build à l'autre.
- `.blend` ouvert depuis un dossier déplacé : textures retrouvées.

## Performances
- **Mesurées sur Galaxy S24 : aucune.** À faire sur l'appareil, dans le jeu.
- **Estimées** : 4 combattants ≈ 94 000 triangles et 8 matériaux, a priori confortable pour un S24. Mémoire vidéo ≈ 21 Mo par combattant en ASTC 4×4, contre ≈ 84 Mo sans compression.
- **À régler à l'étape F** : dans le test, Godot a importé les textures **sans compression**.

## Limites connues
- Cheveux peints et sculptés dans la surface : très bien à distance de combat, l'effet « casque » se devine en très gros plan.
- Lèvres légèrement entrouvertes. Une lumière sans ombres peut faire scintiller la commissure.
- Pas de cils en géométrie, pas de transluminescence de la peau.
- Les pénétrations du short en mouvement (high kick) ne pourront être jugées qu'après l'étape C.
- La simulation de tissu a été essayée puis abandonnée (elle traversait le corps) : les plis sont sculptés.

## Fichiers
- `source/fighter_001.blend` : source éditable.
- `textures/` : 6 PNG.
- `scripts/` : pipeline. `BLENDER=/chemin/blender ./build_all.sh <dossier_travail>` (environ 3 min).
- `docs/` : images et contrôles.
- Les dossiers `source/`, `scripts/` et `docs/` contiennent un `.gdignore` : Godot ne tentera pas de les importer.

Aucun fichier existant du dépôt n'a été modifié.
