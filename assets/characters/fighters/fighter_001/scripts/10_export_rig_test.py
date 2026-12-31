"""Étape C3 : GLB riggé de test (poses de contrôle en animation) + valeurs attendues pour comparaison dans Godot.

blender -b <fighter>/source/fighter_001.blend -P 10_export_rig_test.py -- <dossier_projet_godot>
Ne modifie pas le .blend. Le GLB livré au jeu sera produit à l'étape F.
"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from mathutils import Vector
from f001_common import argv, verts
from f001_poses import POSES, Poser

OUT = argv()[0]; O = bpy.data.objects; rig = O["Fighter001_Rig"]; P = Poser(rig); sc = bpy.context.scene; sc.render.fps = 30
act = bpy.data.actions.new("TEST_poses"); rig.animation_data_create(); rig.animation_data.action = act
exp = {}; HOLD = 30
vp = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "fighter_001_volumes.json"); VOL = json.load(open(vp))["volumes"] if os.path.exists(vp) else []
conv = lambda v: [v[0], v[2], -v[1]]                       # Blender (Z haut) -> glTF / Godot (Y haut)
O["REF_BodyFull"].hide_viewport = True
for i, n in enumerate(["repos"] + list(POSES)):
    f = i * HOLD; P.reset()
    if n != "repos": POSES[n](P)
    for b in rig.pose.bones:
        if "Twist" in b.name: continue                     # volontairement non animés : c'est Godot qui doit les piloter
        b.keyframe_insert("rotation_quaternion", frame=f)
        if b.name == "Hips": b.keyframe_insert("location", frame=f)
    dg = bpy.context.evaluated_depsgraph_get(); co = {}
    for m in ("Body", "Shorts"):
        c = verts(bpy.data.meshes.new_from_object(O[m].evaluated_get(dg))); np.stack([c[:, 0], c[:, 2], -c[:, 1]], 1).astype("<f4").tofile(os.path.join(OUT, f"exp_{n}_{m}.bin"))
    exp[n] = dict(time=f / 30, bones={b.name: conv(b.head) for b in rig.pose.bones})
    if VOL:                                               # centre et axe attendus de chaque capsule (étape D)
        exp[n]["volumes"] = {v["name"]: [[conv(rig.pose.bones[v["bone"]].matrix @ Vector(q["center"])), conv(rig.pose.bones[v["bone"]].matrix.to_3x3() @ Vector(q["axis"]))] for q in v["shapes"]] for v in VOL}
json.dump(exp, open(os.path.join(OUT, "expected.json"), "w"))
sc.frame_start, sc.frame_end = 0, len(POSES) * HOLD
for b in rig.pose.bones:
    if "Twist" in b.name: b.rotation_quaternion = (1, 0, 0, 0)
bpy.ops.object.select_all(action="DESELECT")
for n in ("Body", "Shorts", "Fighter001_Rig"): O[n].hide_viewport = False; O[n].select_set(True)
bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, "fighter_001_rig_test.glb"), export_format="GLB", use_selection=True, export_yup=True, export_skins=True, export_influence_nb=4,
    export_animations=True, export_animation_mode="ACTIVE_ACTIONS", export_force_sampling=False, export_def_bones=False, export_optimize_animation_size=False)
print("EXPORT", len(exp), "poses")
