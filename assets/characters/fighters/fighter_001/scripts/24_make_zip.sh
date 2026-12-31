#!/usr/bin/env bash
# Étape F3 : ZIP prêt à décompresser dans un projet Godot, avec textures réglées pour Android (compression VRAM).
#   GODOT=/chemin/godot ./24_make_zip.sh <sortie.zip>
set -euo pipefail
ROOT="$(dirname "$(cd "$(dirname "$0")" && pwd)")"; OUT="$(realpath -m "${1:?fichier zip}")"; R=assets/characters/fighters/fighter_001
T="$(mktemp -d /tmp/fighter_zip.XXXXXX)"      # dossier temporaire laissé au système : ce script ne supprime rien
mkdir -p "$T/p/$R" "$T/z/$R"; printf 'config_version=5\n[rendering]\ntextures/vram_compression/import_etc2_astc=true\n' > "$T/p/project.godot"; cp "$ROOT/fighter_001.glb" "$T/p/$R/"
"${GODOT:-godot}" --headless --path "$T/p" --import > "$T/log" 2>&1     # Godot extrait les textures du GLB et écrit leurs fichiers .import
cp "$ROOT"/fighter_001.glb "$ROOT"/fighter_001*.{tscn,gd,gdshader,gdshaderinc} "$T/z/$R/"; cp "$T/p/$R"/*.png "$T/p/$R"/*.png.import "$T/z/$R/"; cp "$ROOT/LISEZMOI.txt" "$T/z/"
for f in "$T/z/$R"/*.png.import; do
  hq=true; nm=2; case "$f" in *normal*) hq=false; nm=1;; esac
  sed -i "s/^compress\/mode=.*/compress\/mode=2/; s/^compress\/high_quality=.*/compress\/high_quality=$hq/; s/^compress\/normal_map=.*/compress\/normal_map=$nm/; s/^detect_3d\/compress_to=.*/detect_3d\/compress_to=0/" "$f"
done
[ "$(ls "$T/z/$R"/*.png | wc -l)" = 6 ] || { cat "$T/log"; exit 1; }
(cd "$T/z" && zip -qr "$T/out.zip" .); mv -f "$T/out.zip" "$OUT"; echo "ZIP $OUT $(du -k "$OUT" | cut -f1) Ko"
