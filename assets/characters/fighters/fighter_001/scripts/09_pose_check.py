"""Étape C2 : mesure des déformations dans chaque pose de contrôle.

blender -b <fighter>/source/fighter_001.blend -P 09_pose_check.py -- <rapport.json|-> [dossier_rendus] [pose1,pose2...] [vue1,vue2]
"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree
import f001_common as C
from f001_common import argv, edges, verts
from f001_poses import POSES, Poser

A = argv(); O = bpy.data.objects; rig = O["Fighter001_Rig"]; P = Poser(rig); mats = {n: O[n].data.materials[0] for n in ("Body", "Shorts")}
O["REF_BodyFull"].hide_viewport = False


def tri(me): me.calc_loop_triangles(); a = np.empty(len(me.loop_triangles) * 3, np.int32); me.loop_triangles.foreach_get("vertices", a); return a.reshape(-1, 3)
def ev(o): return bpy.data.meshes.new_from_object(o.evaluated_get(bpy.context.evaluated_depsgraph_get()))
def nrm(c, t): return np.cross(c[t[:, 1]] - c[t[:, 0]], c[t[:, 2]] - c[t[:, 0]])
def vol(c, t): return np.einsum("ij,ij->i", c[t[:, 0]], np.cross(c[t[:, 1]], c[t[:, 2]])).sum() / 6


P.reset(); R0 = {n: verts(O[n].data) for n in ("Body", "Shorts", "REF_BodyFull")}; T = {n: tri(O[n].data) for n in R0}; E = {n: edges(O[n].data) for n in R0}
WG = {n: (lambda o: (lambda W: [W.__setitem__((v.index, g.group), g.weight) for v in o.data.vertices for g in v.groups] and W)(np.zeros((len(o.data.vertices), len(o.vertex_groups)))))(O[n]) for n in ("Body", "Shorts")}
cov = np.where((R0["Body"][:, 2] > .672) & (R0["Body"][:, 2] < 1.018) & (np.abs(R0["Body"][:, 0]) < .235))[0]
rep = {}; sel = A[2].split(",") if len(A) > 2 and A[2] else list(POSES)
for name in ["repos"] + sel:
    P.reset()
    if name != "repos": POSES[name](P)
    r = {}; M = {b.name: np.array((b.matrix @ rig.data.bones[b.name].matrix_local.inverted()).to_3x3()) for b in rig.pose.bones}; cur = {}
    for n in ("Body", "Shorts"):
        o = O[n]; me = ev(o); c = verts(me); cur[n] = c; e = E[n]; l0 = np.linalg.norm(R0[n][e[:, 0]] - R0[n][e[:, 1]], axis=1); l1 = np.linalg.norm(c[e[:, 0]] - c[e[:, 1]], axis=1); q = l1 / np.maximum(l0, 1e-9); big = l0 > .004
        n0, n1 = nrm(R0[n], T[n]), nrm(c, T[n]); a = np.linalg.norm(n1, axis=1) / np.maximum(np.linalg.norm(n0, axis=1), 1e-12)
        D = np.stack([M[g.name] for g in o.vertex_groups]); RT = np.einsum("ij,jkl->ikl", WG[n][T[n]].mean(1), D); ex = np.einsum("ijk,ik->ij", RT, n0)     # normale attendue d'après les os
        cs = np.einsum("ij,ij->i", ex, n1) / np.maximum(np.linalg.norm(ex, axis=1) * np.linalg.norm(n1, axis=1), 1e-15); sz = np.linalg.norm(n0, axis=1) > 2e-6
        r[n] = dict(etirement_p99=round(float(np.percentile(q[big], 99)), 2), etirement_max=round(float(q[big].max()), 2), compression_p1=round(float(np.percentile(q[big], 1)), 2), triangles_retournes=int(((cs < -.2) & sz).sum()), triangles_ecrases=int(((a < .08) & sz).sum()))
        w = (cs < -.2) & sz
        if w.any(): r[n]["ou_repos"] = R0[n][T[n][w]].mean(1).round(2)[:4].tolist()
        i = np.where(big)[0][q[big].argmax()]; r[n]["max_ou"] = R0[n][e[i]].mean(0).round(2).tolist()
        cur[n + "_me"] = me
    cr = verts(ev(O["REF_BodyFull"])); r["volume_pct"] = round(100 * vol(cr, T["REF_BodyFull"]) / vol(R0["REF_BodyFull"], T["REF_BodyFull"]), 1)
    tree = BVHTree.FromPolygons([Vector(v) for v in cur["Shorts"]], [tuple(p.vertices) for p in O["Shorts"].data.polygons]); dep, where = [], []
    for i in cov:
        h, nn, _, d = tree.find_nearest(Vector(cur["Body"][i])); s = (Vector(cur["Body"][i]) - h).dot(nn)
        if s > .001 and d < .04: dep.append(s); where.append(R0["Body"][i].round(2).tolist())
    r["peau_hors_short"] = dict(points=len(dep), sur=len(cov), max_mm=round(1e3 * max(dep), 1) if dep else 0)
    rep[name] = r; print("POSE %-14s vol %.1f%% | corps etir p99 %.2f max %.2f %s retournes %d ecrases %d | short max %.2f retournes %d | peau hors short %d (%.0f mm)" % (name, r["volume_pct"], r["Body"]["etirement_p99"], r["Body"]["etirement_max"], r["Body"]["max_ou"], r["Body"]["triangles_retournes"], r["Body"]["triangles_ecrases"], r["Shorts"]["etirement_max"], r["Shorts"]["triangles_retournes"], len(dep), r["peau_hors_short"]["max_mm"]), r["Body"].get("ou_repos", ""), "short:", r["Shorts"].get("ou_repos", ""), "peau:", where[:3], "torsion bras %d/%d hanche %d/%d" % tuple(round(np.degrees(P.axial(q))) for q in ("LeftUpperArm", "RightUpperArm", "LeftUpperLeg", "RightUpperLeg")))
    if len(A) > 1 and A[1] and name != "repos":
        obs = []
        for n in ("Body", "Shorts"): m = cur[n + "_me"]; m.materials.clear(); m.materials.append(mats[n]); m.shade_smooth(); obs.append(O.new("pv_" + n, m))
        C.VIEWS.update(ep=(.3, 1.45, .95, (560, 560)), eb=(3.5, 1.42, .95, (560, 560)), ha=(.5, .90, .95, (560, 560)), hb=(3.6, .88, .95, (560, 560)), pa=(.45, .98, 2.25, (620, 620)), pb=(-.75, .98, 2.25, (620, 620)), pc=(3.6, .98, 2.25, (620, 620)), pd=(1.5708, .98, 2.25, (620, 620)))
        C.preview(obs, os.path.join(A[1], name), (A[3] if len(A) > 3 else "pa").split(","), 8)
if A and A[0] != "-": json.dump(rep, open(A[0], "w"), indent=1)
# garde-fous : seuils posés juste au-dessus des valeurs mesurées à la validation de l'étape C
for n, r in rep.items():
    b = r["Body"]; assert r["volume_pct"] > 90 and b["etirement_p99"] < 2.0 and b["etirement_max"] < 7 and b["triangles_retournes"] < 75 and r["peau_hors_short"]["points"] <= 12, "regression des deformations : " + n
print("POSE controle OK :", len(rep) - 1, "poses dans les seuils")
