"""Étape D1 : hurtboxes et hitboxes (capsules, une ou plusieurs par zone) ajustées à la peau sur les 10 poses de combat, attachées aux os.

blender -b <fighter>/source/fighter_001.blend -P 12_volumes.py
Écrit : fighter_001_volumes.json (données), fighter_001_volumes.tscn (scène Godot), et la collection VOLUMES du .blend (visualisation).
Chaque capsule est exprimée dans le repère de son os (Y le long de l'os) : centre, axe, demi-longueur, rayon.
"""
import json, math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree
from f001_common import smoothstep, verts
from f001_poses import POSES, Poser
import f001_skeleton as SK

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
HIT_MARGIN = .012            # hitbox légèrement plus généreuse que la peau (m)
LAYER_HURT, LAYER_HIT = 10, 11   # couches physiques proposées : à aligner sur celles du jeu

O = bpy.data.objects; rig, ref = O["Fighter001_Rig"], O["REF_BodyFull"]; ref.hide_viewport = False; P = Poser(rig); rng = np.random.default_rng(4)
c0 = verts(ref.data); x, y, z = c0.T; ax = np.abs(x); names = [g.name for g in ref.vertex_groups]; W = np.zeros((len(c0), len(names)))
for v in ref.data.vertices:
    for g in v.groups: W[v.index, g.group] = g.weight
w = lambda *k: W[:, [i for i, n in enumerate(names) if any(q == n or (q.endswith("*") and n.startswith(q[:-1])) for q in k)]].sum(1)
area = np.zeros(len(c0))
for p in ref.data.polygons:
    for v in p.vertices: area[v] += p.area / len(p.vertices)
faces = [tuple(p.vertices) for p in ref.data.polygons]

# --- poses : positions de la peau et matrices des os ---------------------------------------------------------
PO = {}
for n in ["repos"] + list(POSES):
    P.reset()
    if n != "repos": POSES[n](P)
    me = bpy.data.meshes.new_from_object(ref.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    PO[n] = (verts(me), {b.name: np.array(b.matrix) for b in rig.pose.bones})
P.reset()
FIST = [n for n in PO if n not in ("repos", "torsion", "corps_plie", "tete_percutee")]

# --- découpage de la peau en zones (côté gauche et axe ; le côté droit est le miroir) ----------------------------
def zones(s, sg):
    m = np.array([sg, 1, 1]); sh, el, kn = SK.J["shoulder"] * m, SK.J["elbow"] * m, SK.J["knee"] * m; u = SK.unit(el - sh); t = (c0 - sh) @ u / np.linalg.norm(el - sh)
    side = sg * x > 0; arm = w(s + "UpperArm", s + "UpperArmTwist"); d = np.linalg.norm(c0 - sh, axis=1); hand = w(s + "Hand", *[s + f + "*" for f in SK.FINGERS]) > .5
    fore = w(s + "LowerArm", s + "LowerArmTwist") > .5; el_ = SK.unit((SK.J["wrist"] - SK.J["elbow"]) * m); q = (c0 - el) @ el_
    Z = {}
    Z["Shoulder"] = side & (d < .118) & (arm + w(s + "Shoulder") > .40) & (t < .34)
    Z["UpperArm"] = side & (arm > .5) & (t >= .22) & ~Z["Shoulder"] | side & (arm > .5) & (t >= .30)
    Z["Forearm"] = fore; Z["Hand"] = hand
    leg = side & (w(s + "UpperLeg", s + "LowerLeg") > .5) & (z < .86)
    Z["Knee"] = leg & (np.abs(z - .505) < .062); Z["Thigh"] = leg & (z > .545); Z["Shin"] = leg & (z < .465); Z["Foot"] = w(s + "Foot", s + "Toes") > .5
    tips = w(*[s + f + k for f in SK.FINGERS for k in ("Intermediate", "Distal")]) > .5
    return Z, tips, q
ZL, TIPL, QL = zones("Left", 1); ZR, TIPR, QR = zones("Right", -1); limb = np.any([v for Z in (ZL, ZR) for k, v in Z.items()], axis=0)
# tête : seulement la peau exposée. L'intérieur de la bouche et des orbites tirerait les capsules vers le dedans (menton à nu de 33 mm)
head = w("Head") > .5; rt = BVHTree.FromPolygons([Vector(q) for q in c0], faces); shown = np.ones(len(c0), bool)
for i in np.where(head)[0]:
    u = Vector(c0[i]) - Vector((0, -.055, float(np.clip(z[i], 1.61, 1.71)))); u.normalize(); hh = rt.ray_cast(Vector(c0[i]) + u * .3, -u, .32); shown[i] = hh[0] is not None and (hh[0] - Vector(c0[i])).length < .006
print("VOL tete : %d sommets exposes sur %d" % ((head & shown).sum(), head.sum())); hidden_head = head & ~shown; neck = ~head & (w("Neck") > .30) & (z > 1.455) & (ax < .085); rest_ = ~(limb | head | neck)
CZ = {"Head": head & shown, "Neck": neck, "Torso": rest_ & (z > 1.175), "Abdomen": rest_ & (z <= 1.175) & (z > 1.0), "Pelvis": rest_ & (z <= 1.0) | (ax < .20) & (z > .84) & (z <= 1.0) & (w("Hips") > .35)}

# --- ajustement -------------------------------------------------------------------------------------------------------
def dist(p, c, d, h): t = np.clip((p - c) @ d, -h, h); return np.linalg.norm(p - c - t[:, None] * d, axis=1)

def fit(pts, wt, axis0, lock=None, it=2600, over=.012, pen=3.0):
    """Recherche locale (1+1)-ES. Coût : peau qui dépasse 3 fois plus pénalisée que volume trop grand."""
    c = np.average(pts, axis=0, weights=wt); d = SK.unit(np.array(axis0, float)); t = (pts - c) @ d; h = max(.5 * (np.quantile(t, .97) - np.quantile(t, .03)) - .05, .005); r = float(np.average(dist(pts, c, d, h), weights=wt))
    v = np.array([*c, *d, h, r]); mask = np.ones(8) if lock is None else np.array(lock, float); sig = .02
    def cost(v):
        d = v[3:6] / np.linalg.norm(v[3:6]); s = dist(pts, v[:3], d, v[6]) - v[7]; t = (pts - v[:3]) @ d
        lo, hi = np.quantile(t, (.02, .98)); end = v[6] + v[7]                       # les bouts ne débordent pas sur la zone voisine
        return np.average(np.where(s > 0, pen * s * s, s * s), weights=wt) + max(0, end - hi - over) ** 2 + max(0, end + lo - over) ** 2
    if lock is not None: v[0] = 0; v[3:6] = SK.unit(np.array(axis0, float))
    best = cost(v)
    for _ in range(it):
        q = v + rng.normal(size=8) * sig * mask * (1, 1, 1, 3, 3, 3, 1, 1)
        if q[6] < 0 or q[7] < .01: continue
        k = cost(q)
        if k < best: v, best, sig = q, k, min(sig * 1.25, .03)
        else: sig = max(sig * .985, 2e-4)
    d = v[3:6] / np.linalg.norm(v[3:6]); return dict(c=v[:3], d=d if d[1] >= 0 else -d, h=float(v[6]), r=float(v[7]), rms=math.sqrt(best))

def local(p, M): R = M[:3, :3]; return (p - M[:3, 3]) @ R
def gather(sel, bone, poses, sg=1, n=170):
    i = np.where(sel)[0]; i = rng.choice(i, min(n, len(i)), replace=False, p=area[i] / area[i].sum()); out = [local(PO[k][0][i], PO[k][1][bone]) * (sg, 1, 1) for k in poses]
    return np.concatenate(out)

ALL = list(PO); LAT, ALONG = (1, 0, 0), (0, 1, 0); mid = [0, 1, 1, 0, 1, 1, 1, 1]; latl = [0, 1, 1, 0, 0, 0, 1, 1]      # verrous : axe médian / capsule transversale
SPEC = {  # zone: (os candidats, axe initial, verrou, poses)
    "Head": (["Head"], ALONG, mid, ALL), "Neck": (["Neck"], ALONG, mid, ALL), "Torso": (["UpperChest", "Chest"], LAT, latl, ALL), "Abdomen": (["Spine", "Chest"], LAT, latl, ALL), "Pelvis": (["Hips"], LAT, latl, ALL),
    "Shoulder": (["UpperArm", "Shoulder"], ALONG, None, ALL), "UpperArm": (["UpperArm"], ALONG, None, ALL), "Forearm": (["LowerArm"], ALONG, None, ALL), "Hand": (["Hand"], ALONG, None, FIST),
    "Thigh": (["UpperLeg"], ALONG, None, ALL), "Knee": (["LowerLeg", "UpperLeg"], ALONG, None, ALL), "Shin": (["LowerLeg"], ALONG, None, ALL), "Foot": (["Foot"], ALONG, None, ALL)}

# zones composées : (sous-partie de la peau, axe initial, verrou). Une capsule seule y laisserait des trous ou du vide.
FRONT = (0, 0, 1)        # Z local = avant pour la tête et la colonne
PARTS = {
    "Head": [(z > 1.672, FRONT, mid), ((z <= 1.705) & (y < -.050), ALONG, mid)],                         # crâne / visage et menton
    "Torso": [(z > 1.300, LAT, latl), (z <= 1.330, LAT, latl), (z > 1.435, LAT, latl)],                  # pectoraux / côtes / trapèzes
    "Pelvis": [(z > .915, LAT, latl), (z <= .945, LAT, latl)]}                                           # bassin / fessiers


def solve(zone, sel_l, sel_r=None, spec=None, extra=0.0, over=.012):
    bones, a, lock, poses = spec or SPEC[zone]; res = []
    for b in bones:
        fs = []
        for sub, a_, l_ in PARTS.get(zone, [(True, a, lock)]):
            pts = gather(sel_l & sub, b if sel_r is None else "Left" + b, poses)
            if sel_r is not None: pts = np.concatenate([pts, gather(sel_r & sub, "Right" + b, poses, -1)])
            if l_ is latl: pts = np.concatenate([pts, pts * (-1, 1, 1)])       # volume neutre gauche / droite
            # pen : la tête est la cible principale, on préfère couvrir un peu trop que pas assez
            f = fit(pts, np.ones(len(pts)), a_, l_, over=over, pen=8.0 if zone == "Head" else 3.0); f["r"] += extra; fs.append(f)
        res.append(dict(bone=b, shapes=fs, rms=float(np.mean([f["rms"] for f in fs]))))
    v = min(res, key=lambda q: q["rms"])
    print("VOL %-9s os %-11s %s rms %4.1f mm" % (zone, v["bone"], " + ".join("r%.0f L%.0f" % (f["r"] * 1e3, 2e3 * (f["h"] + f["r"])) for f in v["shapes"]), v["rms"] * 1e3), ("| ecartes : " + ", ".join("%s %.1f" % (q["bone"], q["rms"] * 1e3) for q in res if q is not v)) if len(res) > 1 else "")
    return v

VOL = []
def emit(kind, zone, f, lateral):
    for s, sg in ((("Left", 1), ("Right", -1)) if lateral else (("", 1),)):
        VOL.append(dict(kind=kind, zone=zone, side=s, name=f"{kind}_{s}{zone}", bone=s + f["bone"], shapes=[dict(center=(q["c"] * (sg, 1, 1)).round(5).tolist(), axis=(q["d"] * (sg, 1, 1)).round(5).tolist(), half=round(q["h"], 5), radius=round(q["r"], 5)) for q in f["shapes"]]))

for k, sel in CZ.items(): emit("Hurt", k, solve(k, sel), False)
for k in ZL: emit("Hurt", k, solve(k, ZL[k], ZR[k], over=-.022 if k == "Knee" else .012), True)
print("VOL --- hitboxes")
m = HIT_MARGIN
emit("Hit", "Fist", solve("Fist", ZL["Hand"], ZR["Hand"], (["Hand"], ALONG, None, FIST), m), True)
emit("Hit", "Elbow", solve("Elbow", ZL["Forearm"] & (QL < .085), ZR["Forearm"] & (QR < .085), (["LowerArm"], ALONG, None, ALL), m), True)
emit("Hit", "Knee", solve("Knee", ZL["Knee"], ZR["Knee"], (["LowerLeg", "UpperLeg"], ALONG, None, ["genou", "accroupi", "garde"]), m, -.022), True)
emit("Hit", "Shin", solve("Shin", ZL["Shin"], ZR["Shin"], None, m), True)
emit("Hit", "Foot", solve("Foot", ZL["Foot"], ZR["Foot"], None, m), True)

# --- mesure : couverture de la peau et débordement, dans chaque pose -----------------------------------------------------
rep = {}; hurt = [v for v in VOL if v["kind"] == "Hurt"]; cap = [dict(q, bone=v["bone"]) for v in hurt for q in v["shapes"]]; fi = (np.arange(160) + .5) / 160; ph = np.pi * (1 + 5 ** .5) * np.arange(160); SPH = np.stack([np.cos(ph) * np.sqrt(1 - (1 - 2 * fi) ** 2), np.sin(ph) * np.sqrt(1 - (1 - 2 * fi) ** 2), 1 - 2 * fi], 1)
def world(v, M): R, T = M[v["bone"]][:3, :3], M[v["bone"]][:3, 3]; return R @ np.array(v["center"]) + T, R @ np.array(v["axis"])
for n, (c, M) in PO.items():
    sd = np.min([dist(c, *world(v, M), v["half"]) - v["radius"] for v in cap], axis=0); tips = (TIPL | TIPR) & (n not in FIST) | hidden_head; a = area * ~tips
    cov = 100 * a[sd < .010].sum() / a.sum(); i = np.where(~tips, sd, -1).argmax(); tr = BVHTree.FromPolygons([Vector(q) for q in c], faces); over = []
    for v in cap:
        C, D = world(v, M); S = C + SPH * v["radius"] + np.sign(SPH @ D)[:, None] * D * v["half"]
        for q in S:
            if min(dist(q[None], *world(o, M), o["half"])[0] - o["radius"] for o in cap if o is not v) < 0: continue     # à l'intérieur d'un autre volume
            h, nn, _, dd = tr.find_nearest(Vector(q)); over.append(dd if (Vector(q) - h).dot(nn) > 0 else 0.0)
    rep[n] = dict(peau_couverte_pct=round(cov, 1), peau_hors_volume_max_mm=round(1e3 * float(sd[i]), 1), debordement_moyen_mm=round(1e3 * float(np.mean(over)), 1), debordement_p95_mm=round(1e3 * float(np.quantile(over, .95)), 1), debordement_max_mm=round(1e3 * max(over), 1))
    print("COUV %-14s peau couverte %.1f%% (a 10 mm pres), depassement max %.0f mm en %s | volume dans le vide : moyen %.0f p95 %.0f max %.0f mm" % (n, cov, 1e3 * sd[i], c0[i].round(2).tolist(), 1e3 * np.mean(over), 1e3 * np.quantile(over, .95), 1e3 * max(over)))

# garde-fous : seuils posés juste sous les valeurs mesurées à la validation de l'étape D
assert min(r["peau_couverte_pct"] for r in rep.values()) > 88 and max(r["debordement_moyen_mm"] for r in rep.values()) < 12, "volumes degrades"
face = head & shown & (z < 1.70) & (y < -.11); c, M = PO["repos"]; fd = np.min([dist(c[face], *world(v, M), v["half"]) - v["radius"] for v in cap if v["bone"] == "Head"], axis=0).max()
print("VOL visage : peau au-dela de la hurtbox, max %.0f mm" % (1e3 * fd)); assert fd < .020, "visage mal couvert"

# --- sorties -----------------------------------------------------------------------------------------------------------------
json.dump(dict(unite="m", repere="local a l'os, Y le long de l'os", couche_hurt=LAYER_HURT, couche_hit=LAYER_HIT, marge_hit=HIT_MARGIN, volumes=VOL), open(os.path.join(ROOT, "fighter_001_volumes.json"), "w"), indent=1)
json.dump(rep, open(os.path.join(ROOT, "docs", "etape_d_couverture.json"), "w"), indent=1)

def basis(d):
    y = SK.unit(np.array(d)); x = np.cross(y, (0, 0, 1) if abs(y[2]) < .9 else (1, 0, 0)); x /= np.linalg.norm(x); return np.stack([x, y, np.cross(x, y)], 1)
# Hitbox au repos : monitoring = false ET forme désactivée. Mesuré pour 4 combattants : avec un seul des deux réglages,
# GodotPhysics3D ou Jolt continue à calculer des paires inutiles (~0,45 ms par tick). fighter_001_volumes.gd fait les deux.
fl = lambda q: ("%.6f" % q).rstrip("0").rstrip(".") if abs(q) > 5e-7 else "0"
T = ['[gd_scene format=3]\n', '[ext_resource type="Script" path="res://assets/characters/fighters/fighter_001/fighter_001_volumes.gd" id="1"]\n']
for v in VOL:
    for i, q in enumerate(v["shapes"]): T.append(f'[sub_resource type="CapsuleShape3D" id="{v["name"]}_{i + 1}"]\nradius = {fl(q["radius"])}\nheight = {fl(2 * (q["half"] + q["radius"]))}\n')
T.append('[node name="Volumes" type="Node3D"]\nscript = ExtResource("1")\n')
for b in dict.fromkeys(v["bone"] for v in VOL):
    T.append(f'[node name="{b}" type="BoneAttachment3D" parent="."]\nbone_name = "{b}"\nuse_external_skeleton = true\nexternal_skeleton = NodePath("../..")\n')
    for v in [v for v in VOL if v["bone"] == b]:
        h = v["kind"] == "Hurt"
        T.append(f'[node name="{v["name"]}" type="Area3D" parent="{b}" groups=["{"hurtbox" if h else "hitbox"}"]]\ncollision_layer = {1 << (LAYER_HURT - 1) if h else 1 << (LAYER_HIT - 1)}\ncollision_mask = {0 if h else 1 << (LAYER_HURT - 1)}\nmonitoring = false\nmonitorable = {"true" if h else "false"}\nmetadata/zone = &"{v["zone"]}"\nmetadata/side = &"{v["side"]}"\n')
        for i, q in enumerate(v["shapes"]):
            tr = ", ".join(fl(e) for e in [*basis(q["axis"]).ravel(), *q["center"]])
            T.append(f'[node name="Shape{i + 1}" type="CollisionShape3D" parent="{b}/{v["name"]}"]\ntransform = Transform3D({tr})\nshape = SubResource("{v["name"]}_{i + 1}")\n{"" if h else "disabled = true" + chr(10)}' + ('debug_color = Color(0.1, 0.8, 0.35, 0.35)\n' if h else 'debug_color = Color(0.95, 0.15, 0.1, 0.45)\n'))
open(os.path.join(ROOT, "fighter_001_volumes.tscn"), "w").write("\n".join(T))

col = bpy.data.collections.get("VOLUMES")
if col:
    for o in list(col.objects): bpy.data.objects.remove(o)
else: col = bpy.data.collections.new("VOLUMES"); bpy.context.scene.collection.children.link(col)
FLAT = [dict(q, bone=v["bone"], name=f'{v["name"]}_{i + 1}') for v in VOL for i, q in enumerate(v["shapes"])]
col.hide_viewport = False      # une collection masquée n'est pas évaluée
for v in FLAT:      # aperçu filaire dans Blender, jamais exporté ni rendu
    n = 16; pr = [(-v["half"] - v["radius"], 0)] + [(s * v["half"] + v["radius"] * math.sin(a), v["radius"] * math.cos(a)) for s, A in ((-1, (-60, -30, 0)), (1, (0, 30, 60))) for a in map(math.radians, A)] + [(v["half"] + v["radius"], 0)]
    vs = [(q * math.cos(2 * math.pi * k / n), h, q * math.sin(2 * math.pi * k / n)) for h, q in pr for k in range(n)]; fs = [(i * n + k, i * n + (k + 1) % n, (i + 1) * n + (k + 1) % n, (i + 1) * n + k) for i in range(len(pr) - 1) for k in range(n)]
    me = bpy.data.meshes.new(v["name"]); me.from_pydata(vs, [], fs); o = bpy.data.objects.new(v["name"], me); col.objects.link(o); o.display_type = "WIRE"; o.hide_render = True
    o.parent = rig; o.parent_type = "BONE"; o.parent_bone = v["bone"]; L = Matrix(basis(v["axis"]).tolist()).to_4x4(); L.translation = v["center"]; o.matrix_parent_inverse = Matrix(); o.matrix_basis = Matrix.Translation((0, -rig.data.bones[v["bone"]].length, 0)) @ L
bpy.context.view_layer.update(); er = 0
for v in FLAT:
    o = bpy.data.objects[v["name"]]; C, D = world(v, PO["repos"][1]); er = max(er, (o.matrix_world.translation - Vector(C)).length)
assert er < 1e-4, "apercu Blender decale"
ref.hide_viewport = True; col.hide_viewport = True
print("VOL total : %d hurtboxes, %d hitboxes, %d capsules | ecart apercu Blender %.4f mm" % (len(hurt), len(VOL) - len(hurt), len(FLAT), er * 1e3))
bpy.ops.wm.save_as_mainfile(filepath=bpy.data.filepath, compress=True)
