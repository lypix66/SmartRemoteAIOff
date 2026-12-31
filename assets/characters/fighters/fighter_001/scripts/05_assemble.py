"""Étape B5 : assemble le .blend source (maillages de jeu + matériaux PBR) et rend les vues de contrôle.

blender -b <travail>/body.blend -P 05_assemble.py -- <travail> <dossier_fighter> <save|vue1,vue2...> [dossier_rendus]
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
from f001_common import argv, normals, preview, set_verts, smoothstep, verts
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree

WORK, ROOT, MODE = argv()[:3]
with bpy.data.libraries.load(os.path.join(WORK, "shorts.blend")) as (s, d): d.objects = ["Shorts"]
O = bpy.data.objects; body, shorts, ref = O["Body"], O["Shorts"], O["REF_BodyFull"]
sc = bpy.context.scene
if shorts.name not in sc.collection.objects: sc.collection.objects.link(shorts)
bpy.data.objects.remove(O["HIGH_Body"])

# peau recouverte par le tissu légèrement rentrée : évite qu'elle perce le short (invisible, après bake)
c = verts(body.data); z, ax = c[:, 2], np.abs(c[:, 0])
ins = (.007 * smoothstep(.668, .700, z) * (z < .85) + .003 * smoothstep(1.014, .995, z) * (z > .85)) * (ax < .24)
c -= normals(body.data) * ins[:, None]
tree = BVHTree.FromPolygons([v.co for v in shorts.data.vertices], [tuple(p.vertices) for p in shorts.data.polygons])
for i in np.where((z > .672) & (z < 1.012) & (ax < .235))[0]:
    h, nn, _, _ = tree.find_nearest(Vector(c[i])); d = (Vector(c[i]) - h).dot(nn)
    mg = .003 + .004 * smoothstep(.680, .720, c[i, 2]) * (c[i, 2] < .85)          # marge accrue là où le tissu travaille
    if d > -mg: c[i] -= np.array(nn) * (d + mg)
set_verts(body.data, c)


def pbr(name, key, double):
    m = bpy.data.materials.new(name); m.use_nodes = True; m.use_backface_culling = not double; nt = m.node_tree; p = nt.nodes["Principled BSDF"]
    def tex(k, cs):
        t = nt.nodes.new("ShaderNodeTexImage"); t.image = bpy.data.images.load(os.path.join(ROOT, "textures", f"fighter_001_{key}_{k}.png")); t.image.colorspace_settings.name = cs; return t
    nt.links.new(tex("albedo", "sRGB").outputs[0], p.inputs["Base Color"])
    sp = nt.nodes.new("ShaderNodeSeparateColor"); nt.links.new(tex("orm", "Non-Color").outputs[0], sp.inputs[0])
    nt.links.new(sp.outputs["Green"], p.inputs["Roughness"]); nt.links.new(sp.outputs["Blue"], p.inputs["Metallic"])
    nm = nt.nodes.new("ShaderNodeNormalMap"); nt.links.new(tex("normal", "Non-Color").outputs[0], nm.inputs["Color"]); nt.links.new(nm.outputs[0], p.inputs["Normal"])
    # sortie glTF : occlusion lue par l'exporteur dans ce groupe
    g = bpy.data.node_groups.get("glTF Material Output") or bpy.data.node_groups.new("glTF Material Output", "ShaderNodeTree")
    if "Occlusion" not in [i.name for i in g.interface.items_tree]: g.interface.new_socket("Occlusion", in_out="INPUT", socket_type="NodeSocketFloat")
    gn = nt.nodes.new("ShaderNodeGroup"); gn.node_tree = g; nt.links.new(sp.outputs["Red"], gn.inputs["Occlusion"])
    return m


for o, m in ((body, pbr("M_Fighter001_Body", "body", False)), (shorts, pbr("M_Fighter001_Shorts", "shorts", True))):
    o.data.materials.clear(); o.data.materials.append(m)
if MODE == "save":
    ref.hide_render = True; ref.hide_viewport = True
    bpy.ops.outliner.orphans_purge(do_recursive=True);
    p = os.path.join(ROOT, "source", "fighter_001.blend"); bpy.ops.wm.save_as_mainfile(filepath=p, compress=True)
    for i in bpy.data.images:                      # chemins relatifs : le .blend reste lisible une fois déplacé avec son dossier
        if i.filepath: i.filepath = bpy.path.relpath(os.path.abspath(bpy.path.abspath(i.filepath)))
    bpy.ops.wm.save_as_mainfile(filepath=p, compress=True)
    print("ASM enregistre", p, os.path.getsize(p) // 1024, "Ko")
else:
    preview([body, shorts], os.path.join(argv()[3], "p"), MODE.split(","), 16, 1.0)
