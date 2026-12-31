#!/usr/bin/env bash
# Reconstruit fighter_001 (étapes B à F) de zéro. Environ 3 min sur 4 coeurs, sans GPU.
#   BLENDER=/chemin/blender ./build_all.sh <dossier_travail>
# Blender 4.5 LTS requis. La base anatomique CC0 (50 Mo) est téléchargée si absente.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(dirname "$HERE")"; W="$(mkdir -p "${1:?dossier de travail}" && cd "$1" && pwd)"
BLENDER="${BLENDER:-blender}"; STEP="${STEP:-all}"
SRC="$W/human-base-meshes-bundle-v1.4.1/human_base_meshes_bundle.blend"
SHA=811f43accbb31a88266d932f8f5563b2d13586fca0ba2693aad1f5fe582b3515
if [ ! -f "$SRC" ]; then
  curl -fL -o "$W/base.zip" https://download.blender.org/demo/asset-bundles/human-base-meshes/human-base-meshes-bundle-v1.4.1.zip
  echo "$SHA  $W/base.zip" | sha256sum -c -; unzip -qo "$W/base.zip" -d "$W"
fi
b() { "$BLENDER" -b "$@" 2>&1 | { grep -E '^(BODY|SHORTS|NIP|BAKE|TEX|ASM|CHECK|SCULPT|RIG|POSE|VOL|COUV|TISSU|IMPACT|GLB)|Error|Traceback|line [0-9]+' || true; }; [ "${PIPESTATUS[0]}" = 0 ]; }
P=(--python-exit-code 1 -P)
if [ "$STEP" != textures ]; then
  b "${P[@]}" "$HERE/01_build_body.py" -- "$SRC" "$W"
  b "$W/body.blend" "${P[@]}" "$HERE/01b_landmarks.py" -- "$W" & b -t 3 "$W/body.blend" "${P[@]}" "$HERE/02_build_shorts.py" -- "$W"; wait
  k() { b -t 2 "$W/body.blend" "${P[@]}" "$HERE/03_bake.py" -- "$W" "$@"; }
  k body normal 2048 & k body ao 1024 & (k shorts normal 1024; k shorts ao 512; k shorts pos 1024) & (k body pos 2048; k body part 2048) & wait
fi
if [ "$STEP" != geometry ]; then
  for t in body shorts; do b "${P[@]}" "$HERE/04_textures.py" -- "$W" "$ROOT/textures" $t & done; wait
  b "$W/body.blend" "${P[@]}" "$HERE/05_assemble.py" -- "$W" "$ROOT" save
  b "$ROOT/source/fighter_001.blend" "${P[@]}" "$HERE/06_check_geometry.py" -- "$W/fighter_001_static.glb" "$W/check.json"
  b "$ROOT/source/fighter_001.blend" "${P[@]}" "$HERE/08_rig.py"
  b "$ROOT/source/fighter_001.blend" "${P[@]}" "$HERE/09_pose_check.py" -- "$W/poses.json"
  b "$ROOT/source/fighter_001.blend" "${P[@]}" "$HERE/12_volumes.py"
  b "$ROOT/source/fighter_001.blend" "${P[@]}" "$HERE/16_tissues.py"
  b "$ROOT/source/fighter_001.blend" "${P[@]}" "$HERE/17_deform_check.py" -- "$W/impacts.json"
  b "$ROOT/source/fighter_001.blend" "${P[@]}" "$HERE/22_export_glb.py"
fi
