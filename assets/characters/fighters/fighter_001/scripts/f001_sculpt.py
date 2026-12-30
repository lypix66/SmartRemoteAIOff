"""Sculpt procédural : transforme la base CC0 Blender Studio en combattant sec et musclé.

Toutes les cotes sont en mètres, personnage de 1,80 m, face à -Y, pieds à z=0.
"""
import bpy
import numpy as np
from f001_common import HEIGHT, bump, edges, normals, set_verts, smooth, smoothstep, verts

BASE = "GEO-body_male_realistic"


def load_base(blend, level):
    """Charge la base et évalue le multires au niveau demandé. Renvoie (mesh, yeux, facteur, z0)."""
    bpy.ops.wm.open_mainfile(filepath=blend)
    o = bpy.data.objects[BASE]
    mr = next(m for m in o.modifiers if m.type == "MULTIRES")
    sc = bpy.data.scenes.new("work"); sc.collection.objects.link(o); bpy.context.window.scene = sc
    mr.levels = mr.render_levels = level
    bpy.context.view_layer.update()
    me = bpy.data.meshes.new_from_object(o.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    c = verts(me); z0 = c[:, 2].min(); s = HEIGHT / (c[:, 2].max() - z0)
    c[:, 2] -= z0; set_verts(me, c * s)
    eyes = []
    for e in "LR":
        x = bpy.data.objects[f"{BASE}.eye.{e}"]
        m = x.data.copy(); v = np.array([(x.matrix_world @ q.co) - o.matrix_world.translation for q in m.vertices])
        v[:, 2] -= z0; set_verts(m, v * s); eyes.append(m)
    return me, eyes


def warp(c, neck=True):
    """Proportions globales (s'applique aussi au short et aux yeux)."""
    c = c.copy(); x, y, z = c.T; ax = np.abs(x); sg = np.sign(x)
    # V dorsal : épaules et dorsaux élargis, taille affinée ; les bras suivent en bloc.
    w = -1.0 + 2.0 * smoothstep(1.10, 1.27, z)
    arm = smoothstep(.178, .215, ax)
    w = w * (1 - arm) + arm
    w = np.where(z < .98, w * smoothstep(.86, .98, z), w)
    keep = smoothstep(.245, .300, ax) * smoothstep(.55, .65, z) * (z < .98)  # mains et avant-bras, jamais les jambes
    w = w * (1 - keep) + keep
    head = 1 - smoothstep(1.44, 1.52, z)
    c[:, 0] = x + sg * .009 * smoothstep(.05, .18, ax) * w * head
    if neck:  # cou de lutteur
        g = bump(z, 1.525, .028) * (1 - smoothstep(.075, .11, ax))
        c[:, 0] += c[:, 0] * .075 * g; c[:, 1] += (c[:, 1] + .012) * .055 * g
    return c


def face(c):
    """Visage : mâchoire et arcades renforcées, nez de boxeur légèrement dévié."""
    c = c.copy(); x, y, z = c.T; ax = np.abs(x); sg = np.sign(x)
    front = smoothstep(-.075, -.115, y)
    jaw = bump(z, 1.598, .017) * smoothstep(.028, .055, ax) * (1 - smoothstep(-.02, .0, y)) * smoothstep(-.12, -.09, y)
    c[:, 0] += sg * .0045 * jaw
    chin = bump(z, 1.573, .012) * bump(x, 0, .020) * smoothstep(-.10, -.125, y)
    c[:, 1] -= .0025 * chin
    brow = bump(z, 1.700, .0065) * bump(ax, .029, .015) * front
    c[:, 1] -= .0032 * brow; c[:, 2] -= .0014 * brow
    nose = front * bump(x, 0, .013) * smoothstep(1.632, 1.650, z) * (1 - smoothstep(1.675, 1.695, z))
    c[:, 0] += .0016 * nose * bump(z, 1.664, .010) + x * .16 * nose * bump(z, 1.664, .012)
    c[:, 1] -= .0014 * nose * bump(z, 1.669, .005)
    for cx in (.035, -.0351):                     # paupière supérieure abaissée : regard concentré
        e = np.array([cx, -.1301, 1.6821]); r = .0128; q = c - e; d = np.linalg.norm(q, axis=1)
        w = smoothstep(1.75 * r, 1.12 * r, d) * smoothstep(-.0005, .0040, q[:, 2]) * (q[:, 1] < .002)
        a = .135 * w; ca, sa = np.cos(a), np.sin(a)
        c[:, 1] = e[1] + ca * q[:, 1] - sa * np.abs(q[:, 2]) * (q[:, 2] > 0) - (q[:, 2] <= 0) * 0
        c[:, 2] = np.where(w > 0, e[2] + ca * q[:, 2] + sa * q[:, 1], c[:, 2])
    cheek = bump(z, 1.652, .011) * bump(ax, .056, .012) * smoothstep(-.05, -.085, y)
    c[:, 0] += sg * .0016 * cheek; c[:, 1] -= .0012 * cheek
    return c


def muscles(me, level):
    """Amplifie l'anatomie sculptée (masque flou à deux échelles) et précise abdos et dentelés."""
    c = verts(me); ed = edges(me); no = normals(me)
    x, y, z = c.T; ax = np.abs(x)
    f = 4 ** (level - 3)
    zone = (1 - smoothstep(1.47, 1.525, z)) * smoothstep(.10, .17, z)
    zone *= 1 - smoothstep(.37, .41, ax) * smoothstep(1.02, .95, z)
    navel = 1 - bump(np.hypot(x, z - 1.081), 0, .013) * smoothstep(0, -.05, y)
    fine = smooth(c, ed, max(1, int(60 * f))); wide = smooth(fine, ed, int(150 * f))
    d_f = ((c - fine) * no).sum(1); d_w = ((fine - wide) * no).sum(1)
    d_w = np.clip(d_w, -.007, .0095)
    disp = zone * navel * (.75 * d_f + 1.20 * d_w)
    knee = bump(z, .50, .05) * smoothstep(.0, .1, ax); disp *= 1 - .55 * knee
    # --- grand droit : ligne blanche, intersections tendineuses, bords latéraux
    front = smoothstep(-.02, -.075, y) * smoothstep(-.2, -.6, no[:, 1])
    rect = front * (1 - smoothstep(.070, .092, ax)) * smoothstep(1.01, 1.05, z) * (1 - smoothstep(1.228, 1.250, z))
    alba = bump(x + .0016 * np.sin(z * 70), 0, .0080) * smoothstep(1.085, 1.11, z)
    # légère asymétrie gauche/droite et ondulation : un ventre réel n'est pas une grille
    wob = .0022 * np.sin(x * 95 + z * 40) + .0030 * np.sign(x) * smoothstep(0, .02, ax)
    slant = z - .10 * ax + wob
    inter = sum(a * bump(slant, h, w) for h, a, w in ((1.112, .75, .0075), (1.166, 1.0, .0065), (1.216, .85, .0070)))
    pack = np.clip(1 - alba - inter, 0, 1)
    disp += rect * (-.0019 * alba - .0023 * inter + .0016 * pack * smoothstep(1.06, 1.10, z))
    semi = front * bump(ax, .090 - .05 * smoothstep(1.12, 1.0, z), .009) * smoothstep(1.02, 1.07, z) * (1 - smoothstep(1.22, 1.25, z))
    disp -= .0022 * semi
    # --- dentelé antérieur : digitations obliques sur les côtes
    side = smoothstep(.105, .130, ax) * (1 - smoothstep(.185, .20, ax)) * smoothstep(.035, -.01, y) * smoothstep(-.105, -.075, y)
    phase = (z + .55 * (y + .05)) / .031
    disp += .0017 * side * smoothstep(1.135, 1.17, z) * (1 - smoothstep(1.265, 1.30, z)) * np.sin(2 * np.pi * phase)
    c += no * disp[:, None]
    set_verts(me, c)
    return me


HAIRLINE_Y = (-.145, -.130, -.114, -.101, -.092, -.085, -.078, -.071, -.063, -.056, -.047, -.034, -.022, -.012, -.003, .007, .024, .070)
HAIRLINE_Z = (1.766, 1.760, 1.759, 1.753, 1.739, 1.718, 1.696, 1.674, 1.671, 1.690, 1.701, 1.705, 1.701, 1.686, 1.662, 1.641, 1.622, 1.617)


def hair_height(c):
    """Hauteur signée au-dessus de l'implantation (m) ; > 0 = cuir chevelu."""
    x, y, z = c.T
    return np.where(z > 1.58, z - np.interp(y, HAIRLINE_Y, HAIRLINE_Z), -1.0)


def hair_volume(c, no):
    """Coupe courte en dégradé : 8 mm sur le dessus, 1 mm sur les côtés, 0 à l'implantation."""
    h = hair_height(c); z = c[:, 2]
    t = smoothstep(-.002, .032, h) * (.0010 + .0070 * smoothstep(1.728, 1.768, z))
    return c + no * t[:, None]


def build(blend, level):
    me, eyes = load_base(blend, level)
    muscles(me, level)
    set_verts(me, face(warp(verts(me))))
    set_verts(me, hair_volume(verts(me), normals(me)))
    z = verts(me)[:, 2]; print("SCULPT z", z.min().round(4), z.max().round(4))
    return me, eyes
