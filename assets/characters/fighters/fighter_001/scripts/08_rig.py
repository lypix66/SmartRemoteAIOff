"""Étape C1 : squelette humanoïde + skin weights (4 influences max, normalisés).

blender -b <fighter>/source/fighter_001.blend -P 08_rig.py -- [sortie.blend]   (réexécutable : remplace le rig existant)
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from f001_common import argv, bump, edges, smooth, smoothstep, verts
import f001_skeleton as SK

O = bpy.data.objects; body, shorts, ref = O["Body"], O["Shorts"], O["REF_BodyFull"]; sc = bpy.context.scene
for o in [o for o in O if o.type == "ARMATURE"]: bpy.data.objects.remove(o)
for o in (body, shorts, ref):
    o.modifiers.clear(); o.vertex_groups.clear(); o.parent = None; o.hide_viewport = False
rc = verts(ref.data); tree = BVHTree.FromPolygons([Vector(v) for v in rc], [tuple(p.vertices) for p in ref.data.polygons])

# --- base des doigts longs : centrée dans l'épaisseur réelle de la main, un peu côté dos -------------------
fg = {k: [p.copy() for p in v] for k, v in SK.FINGERS.items()}
hy = SK.unit(fg["Middle"][0] - SK.J["wrist"]); palm = np.cross(SK.unit(fg["Index"][0] - fg["Little"][0]), hy); palm = SK.unit(palm if palm[0] < 0 else -palm)
for n in ("Index", "Middle", "Ring", "Little"):
    p = Vector(fg[n][0]); far = .05
    a = tree.ray_cast(p + Vector(palm) * far, -Vector(palm), 2 * far); b = tree.ray_cast(p - Vector(palm) * far, Vector(palm), 2 * far)
    assert a[0] and b[0], n
    fg[n][0] = np.array(b[0] + (a[0] - b[0]) * .44); print("RIG base", n, "epaisseur main %.0f mm" % (1e3 * (a[0] - b[0]).length), fg[n][0].round(4).tolist())

arm = bpy.data.armatures.new("Fighter001_Skeleton"); rig = O.new("Fighter001_Rig", arm); sc.collection.objects.link(rig)
bpy.context.view_layer.objects.active = rig; bpy.ops.object.mode_set(mode="EDIT"); eb = arm.edit_bones
def add(name, parent, h, t, flex):
    e = eb.new(name); e.head, e.tail = h, t; y = SK.unit(t - h); e.align_roll(Vector(SK.unit(flex - flex.dot(y) * y)))
    if parent: e.parent = eb[parent]
for n, (p, h, t, z) in SK.CENTER.items(): add(n, p, h, t, z)
for side, sx in (("Left", 1), ("Right", -1)):
    m = np.array([sx, 1, 1]); L = SK.left_bones(FINGERS=fg)
    for n, (p, h, t, z) in L.items(): add(side + n, (side + p) if p in L else p, h * m, t * m, z * m)
bpy.ops.object.mode_set(mode="OBJECT"); arm.bones["Root"].use_deform = False
names = [b.name for b in arm.bones if b.use_deform]; ix = {n: i for i, n in enumerate(names)}

# toutes les articulations doivent être à l'intérieur du corps
for b in arm.bones:
    if b.name == "Root": continue
    p = b.head_local; h, nn, _, d = tree.find_nearest(p); ok = (p - h).dot(nn) < 0
    if not ok or d < .004: print("RIG ATTENTION", b.name, "dedans" if ok else "DEHORS", "marge %.1f mm" % (1e3 * d))

# --- poids par diffusion de chaleur sur le corps complet fermé ------------------------------------------------
bpy.ops.object.select_all(action="DESELECT"); ref.select_set(True); rig.select_set(True); bpy.context.view_layer.objects.active = rig
bpy.ops.object.parent_set(type="ARMATURE_AUTO")
W = np.zeros((len(rc), len(names))); gi = {g.index: ix[g.name] for g in ref.vertex_groups if g.name in ix}
for v in ref.data.vertices:
    for g in v.groups:
        if g.group in gi: W[v.index, gi[g.group]] = g.weight
print("RIG sommets sans poids apres diffusion :", int((W.sum(1) < 1e-4).sum()))


def refine(W, c, ed):
    """Corrections anatomiques communes au corps de référence et aux maillages de jeu."""
    W = W.copy(); x, y, z = c.T
    # crâne et mâchoire rigides : tout ce qui est au-dessus de la ligne menton -> nuque suit la tête à 100 %
    line = np.interp(y, (-.150, -.095, -.060, .000, .060), (1.560, 1.566, 1.590, 1.606, 1.598))
    k = smoothstep(-.030, .006, z - line) * (np.abs(x) < .12) * (z > 1.50)
    W *= (1 - k)[:, None]; W[:, ix["Head"]] += k
    low = z < 1.50; W[low, ix["Head"]] = 0                                   # la tête ne tire jamais les trapèzes
    # bras : son influence s'arrête à l'aisselle, elle ne descend pas sur les flancs ni sur le ventre
    for s, sg in (("Left", 1), ("Right", -1)):
        m = np.array([sg, 1, 1]); a, e = SK.J["shoulder"] * m, SK.J["elbow"] * m; u = SK.unit(e - a); t = np.clip((c - a) @ u, 0, np.linalg.norm(e - a))
        dist = np.linalg.norm(c - a - t[:, None] * u, axis=1); keep = np.maximum(smoothstep(.128, .078, dist), smoothstep(.235, .265, sg * x))
        for n in ("UpperArm", "UpperArmTwist", "LowerArm", "LowerArmTwist"): W[:, ix[s + n]] *= keep
        W[:, ix[s + "Shoulder"]] *= smoothstep(1.27, 1.36, z)
    # jambes : aucune influence au-dessus du pli de l'aine, la ceinture reste stable
    legs = [i for n, i in ix.items() if "Leg" in n]; take = W[:, legs] * (1 - smoothstep(.990, .925, z))[:, None]
    W[:, legs] -= take; W[:, ix["Hips"]] += take.sum(1)
    # étanchéité gauche / droite : une jambe ou un bras n'influence pas l'autre côté
    for s, sg in (("Left", 1), ("Right", -1)):
        cols = [i for n, i in ix.items() if n.startswith(s)]; keep = smoothstep(-.030, .012, sg * x)
        W[:, cols] *= keep[:, None]
    # mains : seuls la main et ses doigts, plus un raccord au poignet
    for s, sg in (("Left", 1), ("Right", -1)):
        w0 = SK.J["wrist"] * (sg, 1, 1); d = SK.unit((SK.J["wrist"] - SK.J["elbow"]) * (sg, 1, 1)); t = (c - w0) @ d
        m = (sg * x > .30) & (z < 1.05); f = [i for n, i in ix.items() if n.startswith(s) and any(n[len(s):].startswith(q) for q in SK.FINGERS)]
        h = smoothstep(-.022, .020, t) * m; fore = [ix[s + "LowerArm"], ix[s + "LowerArmTwist"]]
        fw = W[:, f] * (m & (t > .012))[:, None]; tot = fw.sum(1); over = np.minimum(tot, 1) / np.maximum(tot, 1e-9)
        arm_part = W[:, fore] / np.maximum(W[:, fore].sum(1, keepdims=True), 1e-9)
        sel = m & (t > -.05)
        W[sel] = 0; W[np.ix_(sel, f)] = (fw * over[:, None])[sel]; r = 1 - W[sel].sum(1); W[sel, ix[s + "Hand"]] = r * h[sel]
        rest = r * (1 - h[sel]); W[np.ix_(sel, fore)] = arm_part[sel] * rest[:, None]
        # avant-bras : transition progressive coude -> poignet vers l'os de torsion
        el = SK.J["elbow"] * (sg, 1, 1); L = np.linalg.norm(SK.J["wrist"] - SK.J["elbow"]); q = (c - el) @ d / L
        g = W[:, fore].sum(1); tw = smoothstep(.18, .92, q); W[:, fore[0]], W[:, fore[1]] = g * (1 - tw), g * tw
    # haut du bras : l'os de torsion domine à l'épaule et s'efface vers le coude
    for s, sg in (("Left", 1), ("Right", -1)):
        m = np.array([sg, 1, 1]); a, e = SK.J["shoulder"] * m, SK.J["elbow"] * m; L = np.linalg.norm(e - a); q = (c - a) @ ((e - a) / L) / L
        up = [ix[s + "UpperArm"], ix[s + "UpperArmTwist"]]; g = W[:, up].sum(1); tw = smoothstep(.80, .12, q); W[:, up[0]], W[:, up[1]] = g * (1 - tw), g * tw
    assert W.sum(1).min() > .05, "sommets prives de poids par les masques"
    return W / W.sum(1, keepdims=True)


def zones(c):
    """Lissage renforcé autour des articulations à grande amplitude."""
    d = lambda j: np.minimum(np.linalg.norm(c - SK.J[j], axis=1), np.linalg.norm(c - SK.J[j] * (-1, 1, 1), axis=1))
    trunk = smoothstep(.93, 1.0, c[:, 2]) * (1 - smoothstep(1.44, 1.50, c[:, 2])) * smoothstep(.24, .20, np.abs(c[:, 0]))
    return np.clip(smoothstep(.17, .08, d("shoulder")) + .7 * smoothstep(.17, .08, d("hip")) + .25 * smoothstep(.09, .04, d("knee")) + .8 * trunk, 0, 1)


red = edges(ref.data); W = refine(smooth(W, red, 2, .5), rc, None); W = refine(smooth(W, red, 9, .6, zones(rc)), rc, None)


def limit(W, n=4, eps=.012):
    W = np.where(W < eps, 0, W); k = np.argsort(-W, 1)[:, n:]; np.put_along_axis(W, k, 0, 1); return W / W.sum(1, keepdims=True)


def write(o, W):
    o.vertex_groups.clear(); W = limit(W)
    for j, n in enumerate(names):
        g = o.vertex_groups.new(name=n)
        for i in np.where(W[:, j] > 0)[0]: g.add([int(i)], float(W[i, j]), "REPLACE")
    m = o.modifiers.get("Armature") or o.modifiers.new("Armature", "ARMATURE"); m.object = rig; m.use_deform_preserve_volume = False
    o.parent = rig; return W


def transfer(c, o=ref, w=W):
    """Interpolation barycentrique des poids w depuis la surface de l'objet o."""
    s = verts(o.data); o.data.calc_loop_triangles(); tris = [tuple(t.vertices) for t in o.data.loop_triangles]; tr = BVHTree.FromPolygons([Vector(v) for v in s], tris)
    out = np.zeros((len(c), len(names)))
    for i, p in enumerate(c):
        h, _, t, _ = tr.find_nearest(Vector(p)); a, b, d = (s[k] for k in tris[t]); q = np.array(h)
        n = np.cross(b - a, d - a); A = n.dot(n); u = np.cross(b - q, d - q).dot(n) / A; v = np.cross(d - q, a - q).dot(n) / A
        out[i] = np.clip([u, v, 1 - u - v], 0, 1) @ w[list(tris[t])]
    return out / out.sum(1, keepdims=True)


bc = verts(body.data); bed = edges(body.data); part = np.zeros(len(body.data.polygons), np.int32); body.data.attributes["part"].data.foreach_get("value", part)
eye = np.unique([v for p in body.data.polygons if part[p.index] == 1 for v in p.vertices])
WB = smooth(transfer(bc), bed, 3, .5, smoothstep(.95, 1.0, bc[:, 2]) * (np.abs(bc[:, 0]) < .30))
pit = np.minimum(*[np.linalg.norm(bc - np.array([sg * .188, .015, 1.305]), axis=1) for sg in (1, -1)])           # pli de l'aisselle : très court, il faut étaler
WB = smooth(WB, bed, 60, .6, smoothstep(.14, .06, pit))              # réglage comparé à 3 autres sur 7 poses; WB[eye] = 0; WB[eye, ix["Head"]] = 1
sco = verts(shorts.data); WS = transfer(sco)
# short : même poids que la peau à la ceinture (sinon elle la perce), mélange large gauche / bassin / droite à l'entrejambe
seam = bump(sco[:, 0], 0, .042) * smoothstep(.70, .80, sco[:, 2]) * smoothstep(.93, .86, sco[:, 2]); WS *= (1 - .80 * seam)[:, None]; WS[:, ix["Hips"]] += .80 * seam
WS = smooth(WS, edges(shorts.data), 16, .6, smoothstep(.985, .93, sco[:, 2])); WS /= WS.sum(1, keepdims=True)
# peau cachée sous le tissu : elle prend les poids du tissu lui-même, donc elle ne peut pas le traverser
cov = np.where((bc[:, 2] > .650) & (bc[:, 2] < 1.030) & (np.abs(bc[:, 0]) < .245))[0]; k = (smoothstep(.650, .705, bc[cov, 2]) * smoothstep(1.030, 1.008, bc[cov, 2]))[:, None]
WB[cov] = WB[cov] * (1 - k) + transfer(bc[cov], shorts, WS) * k
WB, WS = write(body, WB), write(shorts, WS); write(ref, W)
ref.hide_viewport = True; ref.hide_render = True
for n, w in (("Body", WB), ("Shorts", WS)):
    print("RIG", n, "influences max", int((w > 0).sum(1).max()), "moyenne %.2f" % (w > 0).sum(1).mean(), "somme min/max %.4f %.4f" % (w.sum(1).min(), w.sum(1).max()), "os utilises", int((w.sum(0) > 0).sum()))
print("RIG os", len(arm.bones), "dont deformants", len(names))
out = argv()[0] if argv() else bpy.data.filepath
bpy.ops.wm.save_as_mainfile(filepath=out, compress=True)
