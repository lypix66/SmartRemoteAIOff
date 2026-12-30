"""Outils communs du pipeline fighter_001 (bpy + numpy uniquement, aucune autre dépendance)."""
import math
import bpy
import numpy as np
import mathutils

HEIGHT = 1.80  # taille cible en mètres


def argv():
    import sys
    return sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []


def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def bump(x, c, w):
    """Gaussienne centrée en c, d'écart-type w."""
    return np.exp(-0.5 * ((x - c) / w) ** 2)


def verts(me):
    a = np.empty(len(me.vertices) * 3, np.float32)
    me.vertices.foreach_get("co", a)
    return a.reshape(-1, 3).astype(np.float64)


def normals(me):
    a = np.empty(len(me.vertices) * 3, np.float32)
    me.vertex_normals.foreach_get("vector", a)
    return a.reshape(-1, 3).astype(np.float64)


def edges(me):
    a = np.empty(len(me.edges) * 2, np.int32)
    me.edges.foreach_get("vertices", a)
    return a.reshape(-1, 2)


def set_verts(me, co):
    me.vertices.foreach_set("co", co.astype(np.float32).ravel())
    me.update()


def smooth(co, ed, it, lam=0.8, mask=None):
    """Lissage laplacien vectorisé."""
    n = len(co)
    i = np.concatenate([ed[:, 0], ed[:, 1]])
    j = np.concatenate([ed[:, 1], ed[:, 0]])
    deg = np.maximum(np.bincount(i, minlength=n), 1)
    c = co.copy()
    m = lam if mask is None else lam * mask[:, None]
    for _ in range(it):
        avg = np.stack([np.bincount(i, c[j, k], n) for k in range(c.shape[1])], 1) / deg[:, None]
        c += m * (avg - c)
    return c


def material(name, color, rough=0.5):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    p = m.node_tree.nodes["Principled BSDF"]
    p.inputs["Base Color"].default_value = (*color, 1)
    p.inputs["Roughness"].default_value = rough
    return m


VIEWS = {  # nom: (angle autour de Z, centre z, largeur cadrée, résolution)
    "front": (0, .90, 1.94, (600, 800)), "back": (math.pi, .90, 1.94, (600, 800)),
    "side": (math.pi / 2, .90, 1.94, (600, 800)), "q": (.6, .90, 1.94, (600, 800)),
    "torso": (0, 1.28, .72, (700, 700)), "torso_q": (.7, 1.28, .72, (700, 700)),
    "torso_b": (math.pi, 1.28, .72, (700, 700)),
    "face": (0, 1.66, .34, (640, 640)), "face_q": (.6, 1.66, .34, (640, 640)), "face_s": (math.pi / 2, 1.66, .34, (640, 640)),
    "legs": (.5, .45, .95, (640, 700)), "shorts": (.5, .88, .62, (640, 640)), "shorts_b": (math.pi + .4, .88, .62, (640, 640)),
}


def preview(objs, out, views, samples=12, scale=1.0):
    """Rendu de contrôle Cycles CPU dans une scène séparée."""
    sc = bpy.data.scenes.new("preview")
    for o in objs:
        sc.collection.objects.link(o)
    cam = bpy.data.cameras.new("pc"); cam.type = "ORTHO"
    co = bpy.data.objects.new("pc", cam); sc.collection.objects.link(co); sc.camera = co
    piv = []
    for rot, e, c in (((1.0, 0, -.75), 3.0, (1, .96, .9)), ((1.15, 0, 1.1), .8, (.85, .92, 1)), ((1.2, 0, 2.7), 2.2, (1, 1, 1))):
        l = bpy.data.lights.new("pl", "SUN"); l.energy = e; l.color = c; l.angle = .12
        lo = bpy.data.objects.new("pl", l); sc.collection.objects.link(lo); piv.append((lo, rot))
    w = bpy.data.worlds.new("pw"); w.use_nodes = True
    w.node_tree.nodes["Background"].inputs[0].default_value = (.30, .33, .37, 1)
    w.node_tree.nodes["Background"].inputs[1].default_value = .45; sc.world = w
    r = sc.render; r.engine = "CYCLES"; sc.cycles.device = "CPU"; sc.cycles.samples = samples
    sc.cycles.use_denoising = True; sc.cycles.max_bounces = 3; r.use_persistent_data = True
    sc.view_settings.view_transform = "Standard"
    for v in views:
        ang, z, width, res = VIEWS[v]
        cam.ortho_scale = width * 1.0 if res[1] <= res[0] else width
        t = mathutils.Vector((0, 0, z))
        co.location = t + mathutils.Vector((math.sin(ang) * 4, -math.cos(ang) * 4, 0)); co.rotation_euler = (math.pi / 2, 0, ang)
        for lo, rot in piv:
            lo.rotation_euler = (rot[0], 0, rot[2] + ang)
        r.resolution_x, r.resolution_y = int(res[0] * scale), int(res[1] * scale)
        r.filepath = f"{out}_{v}.png"
        bpy.ops.render.render(write_still=True, scene=sc.name)
