"""Étape B3 : bake des cartes techniques (une passe par processus, parallélisable).

blender -b <travail>/body.blend -P 03_bake.py -- <travail> <body|shorts> <normal|ao|pos|part> <résolution>
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from f001_common import argv

WORK, WHAT, PASS, RES = argv()[:4]; RES = int(RES)
with bpy.data.libraries.load(os.path.join(WORK, "shorts.blend")) as (s, d): d.objects = ["Shorts", "HIGH_Shorts"]
O = bpy.data.objects; sc = bpy.data.scenes.new("bake"); bpy.context.window.scene = sc
low, high = (O["Body"], O["HIGH_Body"]) if WHAT == "body" else (O["Shorts"], O["HIGH_Shorts"])
for o in ([low, high] if PASS == "normal" else [O["Body"], O["Shorts"]] if PASS == "ao" else [low]): sc.collection.objects.link(o)
sc.render.engine = "CYCLES"; sc.cycles.device = "CPU"; sc.cycles.use_denoising = False
img = bpy.data.images.new("bake", RES, RES, float_buffer=True, is_data=True)
m = bpy.data.materials.new("bake"); m.use_nodes = True; nt = m.node_tree
low.data.materials.clear(); low.data.materials.append(m)
tn = nt.nodes.new("ShaderNodeTexImage"); tn.image = img; nt.nodes.active = tn
for o in sc.objects: o.select_set(False)
bpy.context.view_layer.objects.active = low; low.select_set(True)
b = sc.render.bake; b.margin = 0; b.use_clear = True
if PASS in ("pos", "part"):
    em = nt.nodes.new("ShaderNodeEmission"); nt.links.new(em.outputs[0], nt.nodes["Material Output"].inputs[0])
    if PASS == "pos": g = nt.nodes.new("ShaderNodeNewGeometry"); nt.links.new(g.outputs["Position"], em.inputs[0])
    else:
        g = nt.nodes.new("ShaderNodeAttribute"); g.attribute_name = "part"; v = nt.nodes.new("ShaderNodeCombineXYZ"); v.inputs[0].default_value = 1
        nt.links.new(g.outputs["Fac"], v.inputs[1]); nt.links.new(v.outputs[0], em.inputs[0])
    sc.cycles.samples = 1; bpy.ops.object.bake(type="EMIT")
elif PASS == "normal":
    high.select_set(True); sc.cycles.samples = 4
    b.use_selected_to_active = True; b.cage_extrusion = .006 if WHAT == "body" else .012; b.max_ray_distance = .014 if WHAT == "body" else .03
    bpy.ops.object.bake(type="NORMAL", normal_space="TANGENT")
else:
    w = bpy.data.worlds.new("w"); sc.world = w; w.light_settings.distance = .35; sc.cycles.samples = 24
    bpy.ops.object.bake(type="AO")
a = np.empty(RES * RES * 4, np.float32); img.pixels.foreach_get(a)
np.save(os.path.join(WORK, f"bake_{WHAT}_{PASS}.npy"), a.reshape(RES, RES, 4)[..., :3])
print("BAKE", WHAT, PASS, RES, "min", a.min().round(3), "max", a.max().round(3))
