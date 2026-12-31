"""Étape E2 : mesure des impacts à pleine force (creux, bourrelet, volume, plis, peau contre short), au repos et en garde.

blender -b <fighter>/source/fighter_001.blend -P 17_deform_check.py -- [rapport.json|-] [dossier_projet_godot : exporte des cas à comparer au shader]
"""
import importlib, json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from f001_common import argv, normals, verts
from f001_deform import deform
from f001_poses import POSES, Poser
tissues = importlib.import_module("16_tissues")

O = bpy.data.objects; rig = O["Fighter001_Rig"]; P = Poser(rig); O["REF_BodyFull"].hide_viewport = False
ZONE = {k: dict(zip(("radius", "depth", "wrap"), v)) for k, v in tissues.T.IMPACTS.items()}
# coup : zone, point de repos visé, direction du coup
HITS = dict(ventre=("Abdomen", (0, -.15, 1.10), (0, 1, 0)), foie=("Abdomen", (-.15, -.06, 1.12), (.8, .6, 0)), pectoral=("Torso", (.09, -.16, 1.32), (0, 1, 0)), cotes=("Torso", (.17, -.02, 1.24), (-1, .2, 0)), joue=("Head", (.055, -.125, 1.625), (-.7, .7, 0)),
    menton=("Head", (0, -.15, 1.572), (0, .4, .9)), nez=("Head", (0, -.175, 1.655), (0, 1, 0)), low_kick=("Thigh", (.21, -.02, .66), (-1, 0, 0)), hanche=("Pelvis", (.18, .02, .92), (-1, 0, 0)), dos=("Torso", (.08, .12, 1.32), (0, -1, 0)), bras=("UpperArm", (.31, .0, 1.27), (-1, 0, -.3)), tibia=("Shin", (.16, -.01, .30), (0, 1, 0)))
T = {n: tissues.compute(O[n]) for n in ("Body", "Shorts", "REF_BodyFull")}; TR = {}
for n in T: O[n].data.calc_loop_triangles(); TR[n] = np.array([tuple(t.vertices) for t in O[n].data.loop_triangles])
area = lambda c, t: np.linalg.norm(np.cross(c[t[:, 1]] - c[t[:, 0]], c[t[:, 2]] - c[t[:, 0]]), axis=1) / 2
nr = lambda c, t: np.cross(c[t[:, 1]] - c[t[:, 0]], c[t[:, 2]] - c[t[:, 0]]); vol = lambda c, t: np.einsum("ij,ij->i", c[t[:, 0]], np.cross(c[t[:, 1]], c[t[:, 2]])).sum() / 6
rep = {}
for pose in ("repos", "garde"):
    P.reset()
    if pose != "repos": POSES[pose](P)
    dg = bpy.context.evaluated_depsgraph_get(); ME = {n: bpy.data.meshes.new_from_object(O[n].evaluated_get(dg)) for n in T}; c = {n: verts(ME[n]) for n in T}; no = {n: normals(ME[n]) for n in T}
    r0 = verts(O["Body"].data); cov = np.where((r0[:, 2] > .672) & (r0[:, 2] < 1.018) & (np.abs(r0[:, 0]) < .235))[0]
    def poke(b, s):
        tr = BVHTree.FromPolygons([Vector(q) for q in s], [tuple(p.vertices) for p in O["Shorts"].data.polygons]); k = 0
        for i in cov: h, nn, _, d = tr.find_nearest(Vector(b[i])); k += (Vector(b[i]) - h).dot(nn) > .001 and d < .05
        return k
    base = poke(c["Body"], c["Shorts"])
    for name, (z, q, d) in HITS.items():
        ref = r0 if z != "Pelvis" else verts(O["Shorts"].data); src = "Body" if z != "Pelvis" else "Shorts"; i = np.linalg.norm(ref - q, axis=1).argmin(); Q = c[src][i]
        N = no[src][i]; D = np.array(d, float); D /= np.linalg.norm(D)
        if pose != "repos": D = -N                                          # en garde : coup perpendiculaire à la peau
        im = dict(q=Q, dir=D, depth=ZONE[z]["depth"], R=ZONE[z]["radius"], wrap=ZONE[z]["wrap"], arm=round(T[src][i, 3]), leg=round(T[src][i, 4]))
        out = {n: deform(c[n], no[n], T[n], [im]) for n in T}; b = out["Body"]; mv = np.linalg.norm(b - c["Body"], axis=1); ins = ((b - c["Body"]) @ D); t = TR["Body"]
        fl = (np.einsum("ij,ij->i", nr(c["Body"], t), nr(b, t)) < 0) & (area(c["Body"], t) > 1e-6); dv = 1e6 * (vol(out["REF_BodyFull"], TR["REF_BodyFull"]) - vol(c["REF_BodyFull"], TR["REF_BodyFull"]))
        x = dict(creux_mm=round(1e3 * max(ins.max(), ((out["Shorts"] - c["Shorts"]) @ D).max()), 1), bourrelet_mm=round(-1e3 * min(ins.min(), 0), 1), etendue_cm=round(100 * 2 * float(np.sqrt(area(c["Body"], t)[(mv[t] > .002).all(1)].sum() / np.pi)), 1), volume_cm3=round(dv, 1), triangles_retournes=int(fl.sum()), peau_hors_short_en_plus=max(0, poke(b, out["Shorts"]) - base))
        rep[f"{pose}/{name}"] = x; print("IMPACT %-6s %-9s" % (pose, name), " ".join(f"{k}={v}" for k, v in x.items()))
# muscles : tout contracté et secoué au maximum ; puis volume regagné en position accroupie avec la contraction automatique
FL = np.array([tissues.T.ABS[5]] + [g[5] for g in tissues.T.GROUPS for _ in (0, 1)] + [0])
def posed(n): dg = bpy.context.evaluated_depsgraph_get(); me = bpy.data.meshes.new_from_object(O[n].evaluated_get(dg)); return verts(me), normals(me)
for pose in ("repos", "garde", "accroupi"):
    P.reset()
    if pose != "repos": POSES[pose](P)
    mu = np.zeros((16, 4)); mu[:, 3] = FL; mu[:15, :3] = np.random.default_rng(2).normal(size=(15, 3)); mu[:15, :3] *= .0075 / np.linalg.norm(mu[:15, :3], axis=1, keepdims=True); n_ = 0
    for o in ("Body", "Shorts"): a, b = posed(o); q = deform(a, b, T[o], (), mu); n_ += int(((np.einsum("ij,ij->i", nr(a, TR[o]), nr(q, TR[o])) < 0) & (area(a, TR[o]) > 1e-6)).sum())
    a, b = posed("REF_BodyFull"); au = np.zeros((16, 4)); w = np.ones(16)
    if pose == "accroupi": w[[0, 9, 10, 11, 12, 13, 14]] = (.27, .8, .8, .6, .6, 0, 0); w[5:9] = 0
    au[:, 3] = FL * w; r_ = [100 * vol(q, TR["REF_BodyFull"]) / vol(verts(O["REF_BodyFull"].data), TR["REF_BodyFull"]) for q in (a, deform(a, b, T["REF_BodyFull"], (), au))]
    rep[f"{pose}/muscles"] = dict(triangles_retournes=n_, peau_hors_short_en_plus=0, volume_pct=round(r_[0], 1), volume_contracte_pct=round(r_[1], 1)); print("IMPACT muscles", pose, rep[f"{pose}/muscles"])
bad = [k for k, x in rep.items() if x["triangles_retournes"] > 0 or x["peau_hors_short_en_plus"] > 3]
print("IMPACT", "controle OK" if not bad else "A CORRIGER : " + ", ".join(bad))
if argv() and argv()[0] != "-": json.dump(rep, open(argv()[0], "w"), indent=1)
if len(argv()) > 1:
    OUT = argv()[1]; P.reset(); cv = lambda a: np.stack([a[..., 0], a[..., 2], -a[..., 1]], -1); cases = {}; r = {n: (verts(O[n].data), normals(O[n].data)) for n in ("Body", "Shorts")}
    MU = np.zeros((16, 4)); MU[:15, 3] = [tissues.T.ABS[5]] + [g[5] for g in tissues.T.GROUPS for _ in (0, 1)]; MU[1, :3] = (.004, -.006, .010); MU[9, :3] = (-.008, .0, .009); MU[0, :3] = (0, -.009, -.006)
    for k, names, mu in (("ventre", ["ventre"], None), ("joue", ["joue"], None), ("low_kick", ["low_kick"], None), ("hanche", ["hanche"], None), ("quatre_a_la_fois", ["ventre", "pectoral", "low_kick", "nez"], None), ("muscles", [], MU)):
        ims = []
        for h in names:
            z, q, d = HITS[h]; o = "Shorts" if z == "Pelvis" else "Body"; i = np.linalg.norm(r[o][0] - q, axis=1).argmin(); d = np.array(d, float); d /= np.linalg.norm(d)
            ims.append(dict(q=r[o][0][i], dir=d, depth=ZONE[z]["depth"], R=ZONE[z]["radius"], wrap=ZONE[z]["wrap"], arm=round(T[o][i, 3]), leg=round(T[o][i, 4]), ripple=.006, phase=1.3))
        for n in r: cv(deform(*r[n], T[n], ims, mu)).astype("<f4").tofile(os.path.join(OUT, f"def_{k}_{n}.bin"))
        cases[k] = dict(a=[[*cv(e["q"]).tolist(), e["R"]] for e in ims], b=[[*(cv(e["dir"]) * e["depth"]).tolist(), e["ripple"]] for e in ims], c=[[e["phase"], e["arm"], e["leg"], e["wrap"]] for e in ims], muscle=np.column_stack([cv(mu[:, :3]), mu[:, 3]]).tolist() if mu is not None else [[0] * 4] * 16)
    json.dump(cases, open(os.path.join(OUT, "deform_cases.json"), "w")); print("IMPACT", len(cases), "cas exportes pour Godot")
assert not bad
