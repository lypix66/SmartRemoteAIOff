"""Étape B6 : contrôles automatiques du maillage de jeu, puis export GLB statique de test.

blender -b <fighter>/source/fighter_001.blend -P 06_check_geometry.py -- <sortie.glb> <rapport.json>
"""
import json, sys
import bpy, bmesh
import numpy as np
glb, rep = sys.argv[sys.argv.index("--") + 1:][:2]
R = {}; lo, hi = np.full(3, 9.0), np.full(3, -9.0)
for n in ("Body", "Shorts"):
    o = bpy.data.objects[n]; me = o.data; bm = bmesh.new(); bm.from_mesh(me); uv = bm.loops.layers.uv.active
    c = np.array([o.matrix_world @ v.co for v in me.vertices]); lo, hi = np.minimum(lo, c.min(0)), np.maximum(hi, c.max(0))
    u = np.array([l[uv].uv[:] for f in bm.faces for l in f.loops])
    # chevauchement UV : rasterisation des centres de texels 1024, un texel ne doit appartenir qu'à un triangle
    me.calc_loop_triangles(); uvl = me.uv_layers.active.data; G = np.zeros((1024, 1024), np.int16)
    for t in me.loop_triangles:
        p = np.array([uvl[i].uv[:] for i in t.loops]) * 1024 - .5; a, b = np.ceil(p.min(0)).astype(int), np.floor(p.max(0)).astype(int)
        if (b < a).any(): continue
        X, Y = np.meshgrid(np.arange(a[0], b[0] + 1), np.arange(a[1], b[1] + 1)); d = [(p[(k + 1) % 3] - p[k]) for k in range(3)]
        w = [d[k][0] * (Y - p[k][1]) - d[k][1] * (X - p[k][0]) for k in range(3)]
        ins = ((w[0] > 1e-6) & (w[1] > 1e-6) & (w[2] > 1e-6)) | ((w[0] < -1e-6) & (w[1] < -1e-6) & (w[2] < -1e-6)); G[np.clip(Y[ins], 0, 1023), np.clip(X[ins], 0, 1023)] += 1
    R[n] = dict(vertices=len(me.vertices), faces=len(me.polygons), triangles=len(me.loop_triangles), quads_pct=round(100 * sum(len(p.vertices) == 4 for p in me.polygons) / len(me.polygons), 1),
        nonmanifold_edges=sum(1 for e in bm.edges if len(e.link_faces) > 2), open_edges=sum(1 for e in bm.edges if len(e.link_faces) == 1), loose_vertices=sum(1 for v in bm.verts if not v.link_faces),
        degenerate_faces=sum(1 for f in bm.faces if f.calc_area() < 1e-9), flipped_neighbours=sum(1 for e in bm.edges if len(e.link_loops) == 2 and e.link_loops[0].vert == e.link_loops[1].vert),
        uv_min=[round(float(q), 4) for q in u.min(0)], uv_max=[round(float(q), 4) for q in u.max(0)], uv_overlap_pct=round(100 * float((G > 1).sum()) / max(1, int((G > 0).sum())), 2), uv_fill_pct=round(100 * float((G > 0).mean()), 1),
        materials=[m.name for m in me.materials])
    bm.free()
R["total_triangles"] = R["Body"]["triangles"] + R["Shorts"]["triangles"]
R["size_m"] = [round(float(q), 3) for q in hi - lo]; R["feet_z"] = round(float(lo[2]), 4)
# pénétrations : points du corps (sommets + centres de faces) sortant du short dans la zone couverte
from mathutils import Vector
from mathutils.bvhtree import BVHTree
S, Bd = bpy.data.objects["Shorts"].data, bpy.data.objects["Body"].data
tree = BVHTree.FromPolygons([v.co for v in S.vertices], [tuple(p.vertices) for p in S.polygons])
pts = [v.co for v in Bd.vertices] + [p.center for p in Bd.polygons]; pts = [p for p in pts if .672 < p.z < 1.015 and abs(p.x) < .235]; bad = []
for p in pts:
    h, nn, _, d = tree.find_nearest(p)
    if (p - h).dot(nn) > .0005: bad.append((round(p.x, 3), round(p.y, 3), round(p.z, 3)))
R["shorts_penetration"] = dict(points_testes=len(pts), points_qui_depassent=len(bad), exemples=bad[:6])
json.dump(R, open(rep, "w"), indent=1); print("CHECK", json.dumps(R))
for n in ("Body", "Shorts"):
    q = R[n]; assert q["nonmanifold_edges"] == q["loose_vertices"] == q["degenerate_faces"] == q["flipped_neighbours"] == 0 and q["uv_overlap_pct"] < .1, n
assert not bad, "la peau perce le short"; assert R["total_triangles"] < 30000 and abs(R["size_m"][2] - 1.80) < .02
bpy.ops.object.select_all(action="DESELECT")
for n in ("Body", "Shorts"): bpy.data.objects[n].select_set(True)
bpy.ops.export_scene.gltf(filepath=glb, export_format="GLB", use_selection=True, export_tangents=False, export_yup=True)
