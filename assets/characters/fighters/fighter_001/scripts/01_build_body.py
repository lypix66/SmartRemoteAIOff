"""Étape B1 : corps haute définition (bake) + maillage de jeu + yeux + atlas UV.

blender -b -P 01_build_body.py -- <human_base_meshes_bundle.blend> <dossier_travail>
"""
import os, sys, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy, bmesh
import mathutils
import numpy as np
from f001_common import argv, edges, set_verts, smooth, smoothstep, verts
import f001_sculpt as SC

SRC, WORK = argv()[:2]

# --- topologie niveaux 0/1 et correspondance exacte vers le niveau 3 ---------------------------
m1, _ = SC.load_base(SRC, 1)
c1 = verts(m1); f1 = [tuple(p.vertices) for p in m1.polygons]
uv1 = np.empty(len(m1.loops) * 2, np.float32); m1.uv_layers[0].data.foreach_get("uv", uv1); uv1 = uv1.reshape(-1, 2)
m0, _ = SC.load_base(SRC, 0)
f0 = [tuple(p.vertices) for p in m0.polygons]; n0 = len(m0.vertices)
raw, _ = SC.load_base(SRC, 3); c3 = verts(raw)
cache = os.path.join(WORK, "map_l1_l3.npy")      # recherche lente (~25 s) : mise en cache
if os.path.exists(cache):
    to3 = np.load(cache)
else:
    kd = mathutils.kdtree.KDTree(len(c3))
    for i, v in enumerate(c3): kd.insert(v, i)
    kd.balance()
    to3 = np.array([kd.find(v)[1] for v in c1]); np.save(cache, to3)
assert np.linalg.norm(c3[to3] - c1, axis=1).max() < 1e-4, "correspondance niveau 1 -> 3 inexacte"

hi, eyes = SC.build(SRC, 3)          # réouvre le fichier : les données ci-dessus sont déjà en numpy
c3 = verts(hi); c1 = c3[to3]
eye_c = [verts(e).mean(0) for e in eyes]; eye_r = float(np.mean([np.ptp(verts(e)[:, 0]) / 2 for e in eyes]))
print("BODY yeux", [e.round(4).tolist() for e in eye_c], "r", round(eye_r, 4))

# --- densité par zone ----------------------------------------------------------------------------
ctr = np.array([c1[list(f)].mean(0) for f in f0]); x, y, z = ctr.T; ax = np.abs(x)
dense = (z > .975) & (z < 1.425) & (ax < .185)
# la cuisse monte loin sous le short : visible par l'ouverture de jambe sur un coup de pied ou de genou
hidden = (z > np.where(ax < .085, .770, .800)) & (z < .998) & (ax < .24)
start = np.cumsum([0] + [len(f) for f in f0])
uc = np.array([uv1[4 * start[i]:4 * start[i + 1]].mean(0) for i in range(len(f0))])
bag = (uc[:, 0] > .765) & (uc[:, 0] < .955) & (uc[:, 1] % 2 > .085) & (uc[:, 1] % 2 < .295)   # îlot UV « intérieur d'orbite »
socket = np.zeros(len(f0), bool)
for e in eye_c:
    socket |= bag & (np.linalg.norm(ctr - e, axis=1) < eye_r * 2.2) & (y > e[1] - .10 * eye_r)

# --- construction : quads x4 en zone dense, raccords explicites au bord ----------------------------
edge_dense = {}
for i, f in enumerate(f0):
    if dense[i] and not hidden[i]:
        for a, b in zip(f, f[1:] + f[:1]): edge_dense[frozenset((a, b))] = True
faces, luv = [], []
for i, f in enumerate(f0):
    if hidden[i] or socket[i]: continue
    n = len(f); s = start[i]
    sub = [f1[s + k] for k in range(n)]; lp = [4 * (s + k) for k in range(n)]
    assert all(sub[k][k % 4] == f[k] for k in range(n)) or n == 3
    def corner(k):  # (sommet, uv) du coin k, du milieu de l'arête k->k+1, du centre
        q = sub[k]; j = q.index(f[k]); o = lp[k]
        return (q[j], uv1[o + j]), (q[(j + 1) % 4], uv1[o + (j + 1) % 4]), (q[(j + 2) % 4], uv1[o + (j + 2) % 4]), (q[(j + 3) % 4], uv1[o + (j + 3) % 4])
    C = [corner(k) for k in range(n)]
    if dense[i]:
        polys = [list(C[k]) for k in range(n)]
    else:
        split = [k for k in range(n) if frozenset((f[k], f[(k + 1) % n])) in edge_dense]
        V = [C[k][0] for k in range(n)]; M = [C[k][1] for k in range(n)]; ce = C[0][2]
        if not split: polys = [V]
        elif len(split) == 1 and n == 4:
            k = split[0]; polys = [[V[k], M[k], V[(k + 2) % 4], V[(k + 3) % 4]], [M[k], V[(k + 1) % 4], V[(k + 2) % 4]]]
        elif len(split) == 2 and n == 4 and split[1] - split[0] == 2:
            k = split[0]; polys = [[V[k], M[k], M[k + 2], V[(k + 3) % 4]], [M[k], V[k + 1], V[k + 2], M[k + 2]]]
        else:
            ring = []
            for k in range(n):
                ring.append(V[k])
                if k in split: ring.append(M[k])
            polys = [[ring[k], ring[(k + 1) % len(ring)], ce] for k in range(len(ring))]
    for p in polys:
        faces.append([q[0] for q in p]); luv.extend(q[1] for q in p)
used = np.unique([v for f in faces for v in f]); re = -np.ones(len(c1), int); re[used] = np.arange(len(used))
low = bpy.data.meshes.new("Body"); low.from_pydata(c1[used].tolist(), [], [[int(re[v]) for v in f] for f in faces])
low.uv_layers.new(name="UVMap").data.foreach_set("uv", np.array(luv, np.float32).ravel())
low.validate(); low.shade_smooth()
body = bpy.data.objects.new("Body", low)

# corps complet non découpé : référence pour le transfert de poids et les collisions (étapes C-E)
full = bpy.data.meshes.new("BodyFull"); full.from_pydata(c1[:n0].tolist(), [], [list(f) for f in f0])
rc = verts(full); set_verts(full, smooth(rc, edges(full), 150, .8, smoothstep(.70, .76, rc[:, 2]) * (1 - smoothstep(.93, .97, rc[:, 2])) * (np.abs(rc[:, 0]) < .10))); full.shade_smooth()
full = bpy.data.objects.new("REF_BodyFull", full)

sc = bpy.data.scenes.new("fighter_001"); bpy.context.window.scene = sc
for o in (body, full): sc.collection.objects.link(o)

# --- pieds : trop denses dans la base (20 % du budget) ----------------------------------------------
vg = body.vertex_groups.new(name="_feet"); lc = verts(low)
vg.add([int(i) for i in np.where(lc[:, 2] < .080)[0]], 1.0, "REPLACE")
total = len(low.polygons)
d = body.modifiers.new("feet", "DECIMATE"); d.decimate_type = "COLLAPSE"; d.vertex_group = "_feet"; d.use_symmetry = True; d.symmetry_axis = "X"
nt = sum(len(p.vertices) - 2 for p in low.polygons); ft = sum(len(p.vertices) - 2 for p in low.polygons if low.vertices[p.vertices[0]].co.z < .080)
d.ratio = 1 - (.52 * ft / nt); d.vertex_group_factor = 1.0
bpy.context.view_layer.objects.active = body
bpy.ops.object.modifier_apply(modifier="feet"); body.vertex_groups.clear()
low = body.data

# --- yeux : dômes légers avec bombé de cornée, UV disque -------------------------------------------------
def dome(name, center, r, seg=20, rings=(0, .16, .30, .44, .52, .70, .92, 1.18, 1.45)):
    vs, fs, uvd = [], [], []
    def pt(t, k):
        a = 2 * math.pi * k / seg; rr = r * (1 + .055 * max(0.0, 1 - (t / .50) ** 2))
        return (center[0] + rr * math.sin(t) * math.cos(a), center[1] - rr * math.cos(t), center[2] + rr * math.sin(t) * math.sin(a))
    def uvp(t, k):
        a = 2 * math.pi * k / seg; q = t / rings[-1] * .5
        return (.5 + q * math.cos(a), .5 + q * math.sin(a))
    vs.append(pt(0, 0))
    for t in rings[1:]: vs += [pt(t, k) for k in range(seg)]
    for k in range(seg):
        fs.append((0, 1 + k, 1 + (k + 1) % seg)); uvd += [(.5, .5), uvp(rings[1], k), uvp(rings[1], k + 1)]
    for i in range(1, len(rings) - 1):
        a0, b0 = 1 + (i - 1) * seg, 1 + i * seg
        for k in range(seg):
            k2 = (k + 1) % seg; fs.append((a0 + k, b0 + k, b0 + k2, a0 + k2))
            uvd += [uvp(rings[i], k), uvp(rings[i + 1], k), uvp(rings[i + 1], k + 1), uvp(rings[i], k + 1)]
    m = bpy.data.meshes.new(name); m.from_pydata(vs, [], fs); m.uv_layers.new(name="UVMap").data.foreach_set("uv", np.array(uvd, np.float32).ravel()); m.shade_smooth()
    o = bpy.data.objects.new(name, m); sc.collection.objects.link(o); return o
eye_o = [dome("Eye_" + s, c, eye_r) for s, c in zip("LR", eye_c)]

# --- atlas UV unique : densité homogène, tête x2, puis pack ---------------------------------------------
part = low.attributes.new("part", "INT", "FACE")        # 0 corps, 1 oeil
for o in eye_o:
    o.data.attributes.new("part", "INT", "FACE").data.foreach_set("value", np.ones(len(o.data.polygons), np.int32))
with bpy.context.temp_override(active_object=body, selected_editable_objects=[body] + eye_o, object=body):
    bpy.ops.object.join()
low = body.data; bm = bmesh.new(); bm.from_mesh(low); uvl = bm.loops.layers.uv.active; bm.faces.ensure_lookup_table()
pa = bm.faces.layers.int["part"]; seen = set(); nisl = 0
for f in bm.faces:
    if f.index in seen: continue
    isl, st = [], [f]; seen.add(f.index)
    while st:
        g = st.pop(); isl.append(g)
        for l in g.loops:
            for l2 in l.edge.link_loops:
                h = l2.face
                if h.index in seen: continue
                a = {l.vert: l[uvl].uv, l.link_loop_next.vert: l.link_loop_next[uvl].uv}; b = {l2.vert: l2[uvl].uv, l2.link_loop_next.vert: l2.link_loop_next[uvl].uv}
                if all((a[v] - b[v]).length < 1e-5 for v in a): seen.add(h.index); st.append(h)
    nisl += 1
    A = sum(g.calc_area() for g in isl); U = 0
    for g in isl:
        p = [l[uvl].uv for l in g.loops]; U += .5 * abs(sum(p[k].x * p[k - 1].y - p[k - 1].x * p[k].y for k in range(len(p))))
    zc = sum(g.calc_center_median().z for g in isl) / len(isl); xc = abs(sum(g.calc_center_median().x for g in isl) / len(isl))
    w = 4.2 if f[pa] == 1 else 2.0 if zc > 1.50 else 1.15 if xc > .33 and zc > .7 else .8 if zc < .74 else 1.0
    if 1.55 < zc < 1.66 and A < .008 and f[pa] == 0 and xc < .05: w = .6        # intérieur de bouche
    k = w * math.sqrt(A / max(U, 1e-9))
    for g in isl:
        for l in g.loops: l[uvl].uv *= k
bm.to_mesh(low); bm.free()
bpy.context.view_layer.objects.active = body; body.select_set(True)
bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT"); bpy.ops.uv.select_all(action="SELECT")
bpy.ops.uv.pack_islands(rotate=True, rotate_method="ANY", scale=True, margin_method="FRACTION", margin=.004, shape_method="CONCAVE")
bpy.ops.object.mode_set(mode="OBJECT")
U = sum(.5 * abs(sum(low.uv_layers[0].data[a].uv.x * low.uv_layers[0].data[b].uv.y - low.uv_layers[0].data[b].uv.x * low.uv_layers[0].data[a].uv.y for a, b in zip(p.loop_indices, list(p.loop_indices)[1:] + [p.loop_start]))) for p in low.polygons)

hi.name = "BodyHigh"; hi.materials.clear(); hi.shade_smooth(); ho = bpy.data.objects.new("HIGH_Body", hi); sc.collection.objects.link(ho)
for s in list(bpy.data.scenes):
    if s != sc: bpy.data.scenes.remove(s)
for o in list(bpy.data.objects):
    if o.name not in sc.collection.objects: bpy.data.objects.remove(o)
bpy.ops.outliner.orphans_purge(do_recursive=True)
np.save(os.path.join(WORK, "eyes.npy"), np.array([*eye_c, [eye_r] * 3]))
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(WORK, "body.blend"), compress=False)
q = sum(len(p.vertices) == 4 for p in low.polygons); t = sum(len(p.vertices) - 2 for p in low.polygons)
print(f"BODY faces {len(low.polygons)} quads {q} ({100*q/len(low.polygons):.0f}%) tris {t} verts {len(low.vertices)} pieds {ft} tris avant, iles UV {nisl}, atlas rempli {100*U:.0f}%")
