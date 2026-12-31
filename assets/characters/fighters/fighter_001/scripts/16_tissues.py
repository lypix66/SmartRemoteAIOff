"""Étape E1 : écrit la carte des tissus dans le maillage (canaux UV T1..T3, lus par le shader dans Godot).

blender -b <fighter>/source/fighter_001.blend -P 16_tissues.py -- [apercu.png]
T1 = (souplesse, poids musculaire)   T2 = (numéro de groupe, bras gauche - droit)   T3 = (jambe gauche - droite, réserve)
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from f001_common import argv, edges, normals, smooth, verts
import f001_common as C
import f001_tissue as T

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); O = bpy.data.objects; rig = O["Fighter001_Rig"]
ARM = ("Shoulder", "UpperArm", "UpperArmTwist", "LowerArm", "LowerArmTwist", "Hand", "Thumb", "Index", "Middle", "Ring", "Little"); LEG = ("UpperLeg", "LowerLeg", "Foot", "Toes")


def side_code(o):
    out = np.zeros((len(o.data.vertices), 2)); nm = [g.name for g in o.vertex_groups]; code = []
    for n in nm:
        s = 1 if n.startswith("Left") else -1 if n.startswith("Right") else 0; r = n.replace("Left", "").replace("Right", "")
        code.append((s * (0 if r == "Shoulder" else 1) if r.startswith(ARM) else 0, s if r.startswith(LEG) else 0))
    for v in o.data.vertices:
        for g in v.groups: out[v.index] += np.array(code[g.group]) * g.weight
    return out


def compute(o):
    c = verts(o.data); s = side_code(o); t = T.tissues(c, normals(o.data), s[:, 0], s[:, 1]); t[:, 0] = smooth(t[:, :1], edges(o.data), 2, .5)[:, 0]; return t


if __name__ == "__main__":
    for n in ("Body", "Shorts"):
        o = O[n]; t = compute(o)
        if n == "Body":        # yeux rigides (le short, lui, garde la souplesse de la peau qu'il couvre : ils bougent ensemble)
            p = np.zeros(len(o.data.polygons), np.int32); o.data.attributes["part"].data.foreach_get("value", p); e = np.unique([v for q in o.data.polygons if p[q.index] == 1 for v in q.vertices]); t[e, :2] = 0
        lv = np.empty(len(o.data.loops), np.int32); o.data.loops.foreach_get("vertex_index", lv)
        for k, (a, b) in dict(T1=(0, 1), T2=(2, 3), T3=(4, 5)).items():
            l = o.data.uv_layers.get(k) or o.data.uv_layers.new(name=k, do_init=False); l.data.foreach_set("uv", np.column_stack([t[lv, a], 1 - t[lv, b]]).astype(np.float32).ravel())      # l'export glTF inverse V
        o.data.uv_layers.active_index = 0; o.data.uv_layers["UVMap"].active_render = True
        w = t[:, 1] > .02; print("TISSU", n, "souplesse min/moy/max %.2f %.2f %.2f" % (t[:, 0].min(), t[:, 0].mean(), t[:, 0].max()), "| groupes :", {T.NAMES[g]: int(((t[:, 2] == g) & w).sum()) for g in np.unique(t[w, 2]).astype(int)})
    B = rig.data.bones; anchors = []
    for i, n in enumerate(T.NAMES):
        g = T.ABS if n == "Abs" else next(q for q in T.GROUPS if n.endswith(q[0])); s = "" if n == "Abs" or g[4] == "UpperChest" else n[:4 if n.startswith("Left") else 5]
        p = np.array(g[1]) * (-1 if n.startswith("Right") else 1, 1, 1); M = np.array(B[s + g[4]].matrix_local); q = (p - M[:3, 3]) @ M[:3, :3]; anchors.append(dict(name=n, bone=s + g[4], anchor=q.round(4).tolist(), bulge=g[5]))
    # données pour Godot, en GDScript : un .json pourrait être oublié à l'export Android
    with open(os.path.join(ROOT, "fighter_001_tissue.gd"), "w") as f:
        f.write("extends RefCounted\n## GÉNÉRÉ par scripts/16_tissues.py : ne pas modifier à la main (sources : scripts/f001_tissue.py).\n\n## Groupes musculaires : nom, os d'ancrage, point d'ancrage (repère de l'os), gonflement maximal (m). Rang = numéro lu par le shader.\nconst MUSCLES := [\n")
        f.writelines('\t[&"%s", &"%s", Vector3(%g, %g, %g), %g],\n' % (a["name"], a["bone"], *a["anchor"], a["bulge"]) for a in anchors)
        f.write("]\n\n## Impact à pleine force par zone : rayon (m), profondeur (m, souplesse 1), enveloppement.\nconst IMPACTS := {\n")
        f.writelines('\t&"%s": Vector3(%g, %g, %g),\n' % (k, *v) for k, v in T.IMPACTS.items()); f.write("}\n")
    if argv():
        obs = []
        for k, mode in enumerate(("soft", "group")):
            for n in ("Body", "Shorts"):
                me = O[n].data.copy(); t = compute(O[n]); col = me.color_attributes.new("c", "FLOAT_COLOR", "POINT"); rng = np.random.default_rng(3); pal = rng.uniform(.15, 1, (15, 3)); pal[2::2] = pal[1::2][:7] * .6
                v = np.column_stack([np.clip(t[:, 0] * 1.3, 0, 1), .12 + .5 * (1 - np.abs(2 * t[:, 0] - 1)), 1 - t[:, 0]]) if mode == "soft" else .12 + (pal[t[:, 2].astype(int)] - .12) * t[:, 1:2]
                col.data.foreach_set("color", np.column_stack([v, np.ones(len(v))]).astype(np.float32).ravel()); m = bpy.data.materials.new("t"); m.use_nodes = True; a = m.node_tree.nodes.new("ShaderNodeAttribute"); a.attribute_name = "c"; m.node_tree.links.new(a.outputs[0], m.node_tree.nodes["Principled BSDF"].inputs[0]); me.materials.clear(); me.materials.append(m)
                for b, rot in ((0, 0), (1, np.pi)):
                    o = O.new("p", me); o.location = ((k * 2 + b) * .98 - 1.47, 0, 0); o.rotation_euler = (0, 0, rot); obs.append(o)
        C.VIEWS["z"] = (0, .92, 4.0, (1500, 760)); C.preview(obs, argv()[0], ["z"], 8)
    else: bpy.ops.wm.save_as_mainfile(filepath=bpy.data.filepath, compress=True)
