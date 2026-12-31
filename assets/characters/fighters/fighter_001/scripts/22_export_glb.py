"""Étape F1 : GLB final (corps, short, squelette, poids, matériaux et textures inclus). Sans animation ni volumes.

blender -b <fighter>/source/fighter_001.blend -P 22_export_glb.py
"""
import os
import bpy
O = bpy.data.objects; rig = O["Fighter001_Rig"]; OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "fighter_001.glb")
for b in rig.pose.bones: b.matrix_basis.identity()
bpy.ops.object.select_all(action="DESELECT")
for n in ("Body", "Shorts", "Fighter001_Rig"): O[n].hide_viewport = False; O[n].select_set(True)
bpy.ops.export_scene.gltf(filepath=OUT, export_format="GLB", use_selection=True, export_yup=True, export_skins=True, export_influence_nb=4, export_def_bones=False, export_animations=False, export_morph=False, export_copyright="Base : Blender Studio Human Base Meshes, CC0")
print("GLB", os.path.getsize(OUT) // 1024, "Ko")
