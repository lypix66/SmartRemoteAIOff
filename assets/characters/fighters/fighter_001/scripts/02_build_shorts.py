"""Étape B2 : short de MMA (patron paramétrique + plis sculptés).

blender -b <travail>/body.blend -P 02_build_shorts.py -- <dossier_travail>
Produit Shorts (jeu) et HIGH_Shorts (bake) dans <travail>/shorts.blend
"""
import os, sys, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from mathutils import Vector, noise
from mathutils.bvhtree import BVHTree
from f001_common import argv, bump, edges, normals, set_verts, smooth, smoothstep, verts

WORK = argv()[0]
SUB = 4                      # subdivision du patron pour la version HD (jeu = 1 sommet sur 4)
NW, NP, NC, NL = 48, 9, 4, 8  # tour de taille, rangs bassin, couture d'entrejambe, rangs jambe
Z_WAIST, Z_CROTCH, Z_HEM = 1.022, .800, .632

# corps de collision : sans bras, bassin lissé
full = bpy.data.objects["REF_BodyFull"]; me = full.data.copy(); c = verts(me); ed = edges(me)
m = smoothstep(.70, .76, c[:, 2]) * (1 - smoothstep(.93, .97, c[:, 2])) * (np.abs(c[:, 0]) < .10)
c = smooth(c, ed, 150, .8, m); set_verts(me, c)
keep = [tuple(p.vertices) for p in me.polygons if all(.40 < c[v, 2] < 1.20 and abs(c[v, 0]) < .245 and not (abs(c[v, 0]) > .20 and c[v, 2] > .98) for v in p.vertices)]
hand = (np.abs(c[:, 0]) > .235)
keep = [f for f in keep if not any(hand[v] for v in f)]
bvh = BVHTree.FromPolygons([Vector(v) for v in c], keep)
bvh_leg = {sd: BVHTree.FromPolygons([Vector(v) for v in c], [f for f in keep if all(sd * c[v, 0] > -.002 for v in f)]) for sd in (1, -1)}
mid = c[(np.abs(c[:, 0]) < .004) & (c[:, 2] > .70) & (c[:, 2] < .95)]
Z_CROTCH = float(mid[:, 2].min()) - .010; print("SHORTS entrejambe du corps z =", round(Z_CROTCH + .010, 3))

NW2, NP2, NC2, NL2 = NW * SUB, NP * SUB, NC * SUB, NL * SUB


def radius(o, d, far=.40, tree=None):
    """Dernière surface rencontrée depuis l'extérieur vers l'axe."""
    h = (tree or bvh).ray_cast(Vector(o) + Vector(d) * far, -Vector(d), far)
    return far - h[3] if h[0] else None


def hull(P):
    """Enveloppe convexe 2D échantillonnée par angle : le tissu ne rentre pas dans les creux."""
    ang = np.arctan2(P[:, 1], P[:, 0]); n = len(P); r = np.linalg.norm(P, axis=1); out = r.copy()
    for i in range(n):
        for j in range(1, n // 3):
            for k in range(1, n // 2 - j, 2):          # corde < 180 deg, sinon elle ne coupe pas le rayon
                a, b = P[(i - j) % n], P[(i + k) % n]
                dx = b - a; dirv = np.array([math.cos(ang[i]), math.sin(ang[i])]); den = dirv[0] * dx[1] - dirv[1] * dx[0]
                if abs(den) < 1e-9: continue
                t = (a[0] * dx[1] - a[1] * dx[0]) / den
                if t > out[i] and t < .30: out[i] = t
    return out


def ring(o, n, a0, a1, z, conv=True, step=1):
    A = a0 + (a1 - a0) * np.arange(n) / n; r = np.zeros(n)
    for i, a in enumerate(A):
        q = radius((o[0], o[1], z), (math.cos(a), math.sin(a), 0)); r[i] = q if q else np.nan
    r = np.where(np.isnan(r), .01, r)              # vide entre les cuisses : c'est l'enveloppe convexe qui tend le tissu
    if conv:
        s = slice(None, None, 4); h = hull(np.stack([r * np.cos(A), r * np.sin(A)], 1)[s])
        r = np.maximum(r, np.interp(np.arange(n), np.append(np.arange(n)[s], n), np.append(h, h[0])))
    return A, r


# bassin : anneaux de la taille à l'entrejambe ; angle 0 = avant (-Y), sens vers +X
cy = .5 * (c[(c[:, 2] > .85) & (c[:, 2] < 1.0) & (np.abs(c[:, 0]) < .2), 1].min() + c[(c[:, 2] > .85) & (c[:, 2] < 1.0) & (np.abs(c[:, 0]) < .2), 1].max())
V, F, UV = [], [], []
grid = np.zeros((NP2 + 1, NW2), int)
for i in range(NP2 + 1):
    t = i / NP2; z = Z_WAIST + (Z_CROTCH - Z_WAIST) * t
    A, r = ring((0, cy), NW2, -math.pi / 2, 1.5 * math.pi, z)
    off = .0055 + .006 * smoothstep(.10, .50, t)
    for k in range(NW2):
        zz = z + (.010 * (1 - t) * (1 - math.cos(A[k] + math.pi / 2)) / 2)      # taille un peu plus haute derrière
        grid[i, k] = len(V); V.append(((r[k] + off) * math.cos(A[k]), cy + (r[k] + off) * math.sin(A[k]), zz))
for i in range(NP2):
    for k in range(NW2):
        k2 = (k + 1) % NW2; F.append((grid[i, k], grid[i + 1, k], grid[i + 1, k2], grid[i, k2]))
# couture d'entrejambe (avant -> arrière)
pf, pb = np.array(V[grid[-1, 0]]), np.array(V[grid[-1, NW2 // 2]]); seam = [grid[-1, 0]]
for i in range(1, NC2):
    t = i / NC2; p = pf + (pb - pf) * t; p[2] -= .012 * math.sin(math.pi * t); seam.append(len(V)); V.append(tuple(p))
seam.append(grid[-1, NW2 // 2])
# jambes
hems, legs = [], []
for side in (1, -1):
    if side == 1: top = [grid[-1, k] for k in range(0, NW2 // 2 + 1)] + seam[-2:0:-1]
    else: top = [grid[-1, k % NW2] for k in range(NW2 // 2, NW2 + 1)] + seam[1:-1]
    n = len(top); T = np.array([V[i] for i in top]); prev = top; rows = [top]
    sel = (np.sign(c[:, 0]) == side) & (np.abs(c[:, 0]) < .235)
    def axis(z):
        q = c[sel & (np.abs(c[:, 2] - z) < .02)]; return np.array([(q[:, 0].min() + q[:, 0].max()) / 2, (q[:, 1].min() + q[:, 1].max()) / 2])
    o0 = axis(Z_CROTCH - .02); a_top = np.unwrap(np.arctan2(T[:, 1] - o0[1], T[:, 0] - o0[0])); r_top = np.hypot(T[:, 0] - o0[0], T[:, 1] - o0[1])
    a_reg = a_top[0] + np.sign(a_top[-1] - a_top[0]) * 2 * math.pi * np.arange(n) / n
    for j in range(1, NL2 + 1):
        t = j / NL2; zt0 = Z_CROTCH + (Z_HEM - Z_CROTCH) * t; o = axis(min(zt0, Z_CROTCH - .02)); row = []
        for k in range(n):
            a = a_top[k] + (a_reg[k] - a_top[k]) * smoothstep(0, .8, t); zt = zt0 + .016 * t * smoothstep(.2, 1, side * math.cos(a)); z = T[k, 2] * (1 - t) + (T[k, 2] + (zt - T[k, 2])) * t
            q = radius((o[0], o[1], z), (math.cos(a), math.sin(a), 0), .16, bvh_leg[side]); q = min(q if q else .09, .125)
            rr = q + .010 + .014 * t; rr = rr + max(r_top[k] - rr, 0) * (1 - smoothstep(0, .85, t)) if r_top[k] > rr else r_top[k] + (rr - r_top[k]) * max(smoothstep(0, .85, t), 0.0)
            x = o[0] + rr * math.cos(a); x = side * max(side * x, .004)
            row.append(len(V)); V.append((x, o[1] + rr * math.sin(a), z))
        for k in range(n):
            k2 = (k + 1) % n; F.append((rows[-1][k], row[k], row[k2], rows[-1][k2]))
        rows.append(row)
    legs.append(rows); hems.append(rows[-1])

mesh = bpy.data.meshes.new("HIGH_Shorts"); mesh.from_pydata(V, [], F); mesh.validate()
bm_ok = sum(1 for p in mesh.polygons if p.area < 1e-9); print("SHORTS patron", len(V), "sommets", len(F), "faces, degenerees", bm_ok)
v = verts(mesh); set_verts(mesh, smooth(v, edges(mesh), 40, .6, 1 - smoothstep(Z_WAIST - .02, Z_WAIST, v[:, 2])))


def push_out(p, gap):
    """Garantit que chaque sommet du tissu est à l'extérieur du corps d'au moins `gap`."""
    p = p.copy(); n = 0
    for i, q in enumerate(p):
        tree = bvh if q[2] > Z_CROTCH else bvh_leg[1 if q[0] >= 0 else -1]
        h, nn, _, _ = tree.find_nearest(Vector(q))
        d = (Vector(q) - h).dot(nn)
        if d < gap: p[i] = q + np.array(nn) * (gap - d); n += 1
    return p, n


so = bpy.data.objects.new("HIGH_Shorts", mesh); sc = bpy.context.scene; sc.collection.objects.link(so)
# --- plis sculptés (déterministes ; une simulation Cloth a été essayée puis écartée : pénétrations) -----
v = verts(mesh); no = normals(mesh); x, y, z = v.T; ax = np.abs(x)
nz = lambda f, o: np.array([noise.noise(Vector((q[0] * f, q[1] * f, q[2] * f * .6 + o))) for q in v])
n1, n2, n3 = nz(9, 0), nz(17, 5), nz(5, 11)
fall = 1 - smoothstep(Z_HEM + .01, Z_CROTCH + .02, z)                     # 1 à l'ourlet, 0 à l'entrejambe
o = np.where(x >= 0, 1, -1)[:, None] * np.array([[.128, 0]]) + np.array([[0, -.022]])
phi = np.arctan2(v[:, 1] - o[:, 1], v[:, 0] - o[:, 0])
drape = np.sin(5 * phi + 5.0 * n3 + 9 * (z - Z_HEM)) * (.6 + .8 * n1)
d = .0050 * fall * drape
wc = 1 - smoothstep(Z_WAIST - .050, Z_WAIST - .034, z)                    # hors ceinture
for sy, zc, amp in ((-1, Z_CROTCH + .012, .0034), (1, Z_CROTCH + .004, .0030)):  # plis en étoile avant / arrière
    s_ = smoothstep(.01, .05, sy * (y + .02)); al = np.arctan2(z - zc, ax + 1e-6); rho = np.hypot(ax, z - zc)
    d += wc * amp * s_ * np.sin(al * 7.5 + 2.2 * n1 + .8 * np.sign(x)) * smoothstep(.015, .05, rho) * (1 - smoothstep(.10, .17, rho))
hip = z - (.895 + .10 * ax + .010 * n3)                                    # pli de flexion de l'aine
d += wc * smoothstep(.03, -.02, y) * smoothstep(.04, .10, ax) * (-.0036 * bump(hip, 0, .0065) + .0022 * bump(hip, .015, .009))
d += wc * (.0030 * n1 + .0016 * n2)
seam = Z_WAIST - .042 + .010 * smoothstep(-.10, .08, y)                      # ceinture : surépaisseur et couture
d += .0016 * smoothstep(seam - .001, seam + .002, z) - .0018 * bump(z, seam - .003, .0022)
set_verts(mesh, v + no * d[:, None])
r = verts(mesh)
for it in range(3): r, npen = push_out(r if it == 0 else smooth(r, edges(mesh), 1, .25), .0060)
set_verts(mesh, r)
gap = []                                                                   # contrôle du profil : écart tissu / corps
for zz in np.arange(.68, .98, .015):
    b_, t_ = c[(np.abs(c[:, 2] - zz) < .014) & (np.abs(c[:, 0]) < .23), 1], r[np.abs(r[:, 2] - zz) < .006, 1]
    gap += [b_.min() - t_.min(), t_.max() - b_.max()]
print("SHORTS ecart max au corps en profil %.0f mm" % (1e3 * max(gap))); assert max(gap) < .045, "le short fait une pointe"
print("SHORTS sommets repousses (derniere passe)", npen)
for o in list(sc.objects):
    if o.name.startswith("COL"): bpy.data.objects.remove(o)

# --- maillage de jeu : un sommet sur SUB + ourlet intérieur ; UV par panneaux -------------------------------
P, Q, U = [], [], []; idx = {}
def vid(i):
    if i not in idx: idx[i] = len(P); P.append(tuple(r[i]))
    return idx[i]
def add(a, uv): Q.append(tuple(vid(i) for i in a)); U.extend(uv)
W = np.linspace(0, 1, NW + 1)
for i in range(NP):
    for k in range(NW):
        a = [grid[i * SUB, k * SUB], grid[(i + 1) * SUB, k * SUB], grid[(i + 1) * SUB, ((k + 1) * SUB) % NW2], grid[i * SUB, ((k + 1) * SUB) % NW2]]
        v0, v1 = 1 - .50 * i / NP, 1 - .50 * (i + 1) / NP; add(a, [(W[k], v0), (W[k], v1), (W[k + 1], v1), (W[k + 1], v0)])
for s_, rows in enumerate(legs):
    n = len(rows[0]) // SUB
    for j in range(NL):
        for k in range(n):
            k2 = (k + 1) % n; a = [rows[j * SUB][k * SUB], rows[(j + 1) * SUB][k * SUB], rows[(j + 1) * SUB][k2 * SUB], rows[j * SUB][k2 * SUB]]
            u0, u1 = .5 * s_ + .5 * k / n, .5 * s_ + .5 * (k + 1) / n; v0, v1 = .485 - .485 * j / NL, .485 - .485 * (j + 1) / NL
            add(a, [(u0, v0), (u0, v1), (u1, v1), (u1, v0)])
P = np.array(P); LOW = P[:, 2] < .80                                     # les cordes du maillage léger coupent la cuisse : marge accrue
P[LOW] = push_out(P[LOW], .0125)[0]
g = bpy.data.meshes.new("Shorts"); g.from_pydata(P.tolist(), [], Q)
uvn = np.array(U, np.float32) * .985 + .0075; g.uv_layers.new(name="UVMap").data.foreach_set("uv", uvn.ravel()); g.validate(); g.shade_smooth()
go = bpy.data.objects.new("Shorts", g); sc.collection.objects.link(go); mesh.shade_smooth()
for o in sc.objects: o.hide_viewport = False
for o in list(sc.objects):
    if o.name not in ("Shorts", "HIGH_Shorts"): bpy.data.objects.remove(o)
bpy.ops.outliner.orphans_purge(do_recursive=True)
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(WORK, "shorts.blend"), compress=False)
t = sum(len(p.vertices) - 2 for p in g.polygons); print("SHORTS jeu", len(g.vertices), "sommets", t, "tris | HD", len(mesh.polygons), "faces | z", r[:, 2].min().round(3), r[:, 2].max().round(3))
