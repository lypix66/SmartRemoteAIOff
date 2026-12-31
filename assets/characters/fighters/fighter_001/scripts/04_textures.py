"""Étape B4 : peinture procédurale des textures PBR à partir des cartes bakées.

blender -b -P 04_textures.py -- <travail> <dossier_textures>
Sorties : fighter_001_{body,shorts}_{albedo,normal,orm}.png   (ORM = occlusion, rugosité, métal)
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np
from f001_common import argv, bump, smoothstep
from f001_sculpt import hair_height

WORK, OUT = argv()[:2]
ONLY = argv()[2] if len(argv()) > 2 else "all"
load = lambda n: np.load(os.path.join(WORK, f"bake_{n}.npy"))
rng = np.random.default_rng(1)
LAT = rng.random((64, 64, 64)).astype(np.float32)


def noise(p, f, o=0.0):
    """Bruit de valeur 3D périodique, sortie [-1, 1]."""
    q = p * np.asarray(f, np.float32) + o; i = np.floor(q).astype(np.int32); t = (q - i).astype(np.float32); t = t * t * (3 - 2 * t)
    i &= 63; j = (i + 1) & 63; x, y, z = i.T; X, Y, Z = j.T; a, b, c = t.T
    l = lambda u, v, w: u + (v - u) * w
    r = l(l(l(LAT[x, y, z], LAT[X, y, z], a), l(LAT[x, Y, z], LAT[X, Y, z], a), b), l(l(LAT[x, y, Z], LAT[X, y, Z], a), l(LAT[x, Y, Z], LAT[X, Y, Z], a), b), c)
    return r * 2 - 1


def fbm(p, f, n=3, o=0.0):
    return sum(noise(p, np.asarray(f) * 2 ** k, o + 7.3 * k) * .5 ** k for k in range(n)) / (2 - .5 ** (n - 1))


def up(a, k):
    """Agrandissement bilinéaire entier."""
    for ax in (0, 1):
        n = a.shape[ax]; x = (np.arange(n * k) + .5) / k - .5; i = np.clip(np.floor(x).astype(int), 0, n - 1); j = np.minimum(i + 1, n - 1)
        t = np.clip(x - i, 0, 1).reshape([-1 if q == ax else 1 for q in range(a.ndim)]).astype(np.float32)
        a = np.take(a, i, ax) * (1 - t) + np.take(a, j, ax) * t
    return a


def dilate(img, m, n=12):
    """Débordement des îlots : évite les coutures en mip-mapping."""
    img = img.copy(); m = m.copy()
    for _ in range(n):
        s = np.zeros_like(img); w = np.zeros(m.shape, np.float32)
        for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0), (1, 1), (-1, -1), (1, -1), (-1, 1)):
            mm = np.roll(m, (dy, dx), (0, 1)); s += np.roll(img, (dy, dx), (0, 1)) * mm[..., None]; w += mm
        g = (~m) & (w > 0); img[g] = s[g] / w[g][:, None]; m |= g
    img[~m] = img[m].mean(0)
    return img


def fill(a, ok, m, n=6):
    """Comble les texels d'îlot que le bake n'a pas couverts (bords) à partir de leurs voisins valides."""
    return np.where(m[..., None], dilate(a, ok & m, n), a)


def blur(a, m, n):
    """Flou à l'intérieur des îlots seulement."""
    m = m.astype(np.float32); a = a * m
    for _ in range(n):
        s = a.copy(); w = m.copy()
        for d, ax in ((1, 0), (-1, 0), (1, 1), (-1, 1)): s += np.roll(a, d, ax); w += np.roll(m, d, ax)
        a = np.where(m > 0, s / np.maximum(w, 1e-6), 0)
    return a


def load_ao(what, m):
    """AO baké en demi-résolution : bords d'îlot comblés avant flou, sinon liserés sombres aux coutures."""
    a = load(what + "_ao")[..., :1]; h = m[::2, ::2] | m[1::2, ::2] | m[::2, 1::2] | m[1::2, 1::2]
    ok = (a[..., 0] > 1e-4); ok &= np.roll(ok, 1, 0) & np.roll(ok, -1, 0) & np.roll(ok, 1, 1) & np.roll(ok, -1, 1)
    f = dilate(a, ok, 6); return up(blur(f[..., 0], h | ok, 2), 2)


def detail_normal(n, h, mpp, m):
    """Ajoute à la normale bakée le relief h (mètres) ; mpp = mètres par texel."""
    gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) / (2 * mpp); gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) / (2 * mpp)
    ok = m & np.roll(m, 1, 0) & np.roll(m, -1, 0) & np.roll(m, 1, 1) & np.roll(m, -1, 1)
    gx, gy = np.where(ok, np.clip(gx, -1.2, 1.2), 0), np.where(ok, np.clip(gy, -1.2, 1.2), 0)
    v = n * 2 - 1; z = np.maximum(v[..., 2], .05); r = np.stack([v[..., 0] / z - gx, v[..., 1] / z - gy, np.ones_like(z)], -1)
    return (r / np.linalg.norm(r, axis=-1, keepdims=True)) * .5 + .5


def texel_size(P, m):
    a = np.linalg.norm(np.roll(P, -1, 1) - P, axis=-1); b = np.linalg.norm(np.roll(P, -1, 0) - P, axis=-1)
    s = np.where(m, np.minimum(np.maximum(a, b), .003), .001); return blur(s, m, 4) + 1e-6


def save(name, a, srgb):
    a = np.clip(a, 0, 1).astype(np.float32); h, w = a.shape[:2]
    im = bpy.data.images.new(name, w, h, alpha=False, is_data=not srgb); px = np.ones((h, w, 4), np.float32); px[..., :3] = a
    im.pixels.foreach_set(px.ravel()); im.filepath_raw = os.path.join(OUT, name + ".png"); im.file_format = "PNG"; im.save()


C = lambda r, g, b: np.array([r, g, b], np.float32) / 255            # couleurs écrites en sRGB
def mix(a, b, t): return a + (b - a) * np.clip(t, 0, 1)[:, None]


def do_body():
    part = load("body_part"); m = part[..., 0] > .5; eye = part[..., 1] > .5
    P = load("body_pos"); N = load("body_normal"); ao = load_ao("body", m)
    N = fill(N, N[..., 2] > .53, m); N[eye & m] = (.5, .5, 1)
    mpp = texel_size(P, m)
    # aisselle : au repos la peau s'y touche, le relief et l'occlusion bakés y sont faux dès que le bras se lève
    Q = P.copy(); Q[..., 0] = np.abs(Q[..., 0]); a_, b_ = np.array([.196, -.055, 1.325], np.float32), np.array([.196, .075, 1.285], np.float32)
    t_ = np.clip(((Q - a_) @ (b_ - a_)) / ((b_ - a_) @ (b_ - a_)), 0, 1); pit = smoothstep(.062, .034, np.linalg.norm(Q - a_ - t_[..., None] * (b_ - a_), axis=-1)) * m
    N += (np.array([.5, .5, 1], np.float32) - N) * pit[..., None]
    flank = np.maximum(pit, smoothstep(.105, .135, Q[..., 0]) * smoothstep(1.02, 1.08, Q[..., 2]) * smoothstep(1.38, 1.32, Q[..., 2]) * (Q[..., 0] < .30))
    ao = 1 - (1 - ao) * (1 - .60 * flank); ao = ao + (np.maximum(ao, .88) - ao) * pit
    nv = N * 2 - 1; cav = -((np.roll(nv[..., 0], -1, 1) - np.roll(nv[..., 0], 1, 1)) + (np.roll(nv[..., 1], -1, 0) - np.roll(nv[..., 1], 1, 0)))
    inn = m.copy()
    for d_ in ((0, 2), (0, -2), (2, 0), (-2, 0)): inn &= np.roll(m, d_, (0, 1))
    cav = blur(np.clip(cav, -.8, .8), inn, 3); cav = fill(np.where(inn, cav, 0)[..., None], inn, m, 5)[..., 0][m]   # prolongé jusqu'au bord : pas de liseré à la couture
    p = P[m]; e = eye[m]; A = ao[m]; x, y, z = p.T; ax = np.abs(x); mp = mpp[m]
    print("TEX texel median tete %.2f mm, corps %.2f mm" % (1e3 * np.median(mp[(z > 1.56) & ~e]), 1e3 * np.median(mp[z < 1.45])))
    head = smoothstep(1.50, 1.56, z); front = smoothstep(-.06, -.10, y); hand = smoothstep(.36, .40, ax) * smoothstep(1.0, .94, z)
    # --- peau : base + marbrures + zones irriguées
    n1, n2, n3 = fbm(p, 14, 3), fbm(p, 45, 3, 3.1), fbm(p, 160, 2, 9.7)
    col = np.tile(C(190, 138, 109), (len(p), 1)); col = mix(col, C(204, 156, 126), .45 * n1 + .25); col = mix(col, C(168, 108, 84), .40 * np.maximum(n2, 0))
    red = np.zeros(len(p), np.float32)
    for c, r, a in (((0, -.158, 1.655), .016, .55), ((.047, -.115, 1.648), .020, .38), ((.088, -.035, 1.665), .024, .50), ((0, -.10, 1.44), .06, .16), ((0, -.02, 1.52), .05, .12)):
        red += a * np.exp(-((ax - c[0]) ** 2 + (y - c[1]) ** 2 + (z - c[2]) ** 2) / (2 * r * r))
    red += hand * (.22 + .25 * smoothstep(.86, .80, z)) + .22 * smoothstep(.09, .03, z) + .22 * bump(z, .50, .035) * smoothstep(-.02, -.06, y) * (ax < .3)
    red += .22 * smoothstep(.27, .31, ax) * bump(z, 1.12, .03) * smoothstep(-.02, .02, y)
    col = mix(col, C(184, 92, 76), red * (.8 + .5 * n2))
    col = mix(col, C(212, 168, 132), .25 * bump(z, 1.735, .02) * front)
    col *= (1 + .035 * n3 + .05 * n1)[:, None]
    # grains de beauté
    for q in p[rng.choice(np.where(~e & (z > .1) & (z < 1.78))[0], 46)]:
        r = rng.uniform(.0007, .0016); col = mix(col, C(104, 62, 46), .75 * smoothstep(r * 1.5, r * .6, np.linalg.norm(p - q, axis=1)))
    # aréoles
    nip = np.load(os.path.join(WORK, "nipples.npy"))
    for q in nip:
        d = np.linalg.norm((p - q) * (1, .9, 1.15), axis=1) + .0012 * n2; col = mix(col, C(134, 80, 66), .80 * smoothstep(.0135, .0095, d)); col = mix(col, C(120, 68, 58), .7 * smoothstep(.0042, .0028, d))
    # veines : crêtes de bruit étirées le long des avant-bras, biceps, mains et pieds
    warpn = .35 * fbm(p, 30, 2, 5.0); rid = 1 - np.abs(noise(p, (34, 34, 13), 2.2) + warpn)
    arm = smoothstep(.215, .25, ax) * smoothstep(1.36, 1.28, z); foot = smoothstep(.16, .10, z) * smoothstep(.02, .05, z)
    vein = smoothstep(.90, .985, rid) * (.9 * arm * (1 - .3 * hand) + .7 * foot) * smoothstep(-.25, .25, noise(p, 9, 8.8))
    col = mix(col, C(140, 112, 104), .20 * vein)
    # --- lèvres
    lx = x / .0315; lm = np.clip(1 - lx ** 2, 0, 1); mz = 1.6062
    up_l = mz + .0098 * lm ** .62 * (1 - .20 * bump(x, 0, .0045)); dn_l = mz - .0100 * lm ** .72
    lip = front * smoothstep(-.0012, .0012, up_l - z) * smoothstep(-.0012, .0012, z - dn_l) * (lm > 0) * smoothstep(-.105, -.115, y)
    col = mix(col, C(164, 100, 86), .62 * lip); col = mix(col, C(92, 44, 42), .75 * lip * bump(z, mz, .0011))
    # --- intérieur de bouche : sombre, sinon un liseré clair apparaît entre les lèvres
    inm = smoothstep(.0055, .0085, y - (-.1520 + 14 * ax ** 2)) * (ax < .038) * (z > 1.576) * (z < 1.632) * (y > -.150) * (y < -.055) * (~e)
    # --- barbe naissante
    jawl = smoothstep(1.655, 1.625, z + .22 * np.maximum(ax - .045, 0)) * smoothstep(1.535, 1.565, z - .25 * np.maximum(y + .10, 0)) * smoothstep(-.035, -.055, y)
    mous = bump(z, 1.6225, .0055) * smoothstep(.036, .026, ax) * front
    beard = np.clip(jawl * (1 - .75 * bump(z, 1.640, .016) * bump(ax, .035, .012)) + .9 * mous, 0, 1) * (1 - lip) * front
    st = rng.random(len(p)).astype(np.float32); stip = smoothstep(.45, .95, st)
    col = mix(col, C(96, 78, 72), beard * (.24 + .10 * n2)); col = mix(col, C(48, 36, 32), beard * .42 * stip)
    # --- sourcils : poils couchés le long de l'arcade
    bx = (ax - .0115) / .0415; bz = 1.6955 + .0078 * np.sin(np.clip(bx, 0, 1) * 2.3) - .0045 * np.clip(bx, 0, 1) ** 2; th = .0047 * (1 - .62 * np.clip(bx, 0, 1)) + .0004
    hs = noise(np.stack([x * 260, (z - .55 * ax) * 1900, y * 60], 1), 1.0, 4.0)
    brow = front * smoothstep(-.03, .06, bx) * smoothstep(1.04, .90, bx) * smoothstep(1.35, .65, np.abs(z - bz) / th + .35 * hs)
    col = mix(col, C(46, 32, 26), .88 * brow * (.80 + .3 * hs))
    # --- cils / bord des paupières
    ey = np.load(os.path.join(WORK, "eyes.npy")); er = ey[2, 0]; de = np.full(len(p), 9.0)
    for c in ey[:2]: de = np.minimum(de, np.linalg.norm(p - c, axis=1))
    upz = z - ey[0, 2]; lash = (~e) * front * smoothstep(1.17, 1.05, de / er)
    col = mix(col, C(120, 66, 58), .55 * lash); col = mix(col, C(30, 20, 18), .92 * lash * smoothstep(-.0005, .0025, upz)); col = mix(col, C(150, 100, 84), .30 * (~e) * front * smoothstep(1.9, 1.25, de / er))
    # --- cheveux : dégradé court, mèches rayonnant depuis l'épi
    hh = hair_height(p.astype(np.float64)).astype(np.float32); cy, cx = .030, .008
    phi = np.arctan2(x - cx, -(y - cy)); rad = np.hypot(x - cx, y - cy) + 1.2 * np.maximum(1.80 - z, 0); u = np.stack([np.cos(phi), np.sin(phi), np.zeros_like(phi)], 1)
    ph = u * 1.0; s1 = noise(np.column_stack([ph[:, 0] * 40, ph[:, 1] * 40, rad * 130]), 1.0, 1.0); s2 = noise(np.column_stack([ph[:, 0] * 95, ph[:, 1] * 95, rad * 210]), 1.0, 2.0); s3 = noise(np.column_stack([ph[:, 0] * 200, ph[:, 1] * 200, rad * 330]), 1.0, 3.0)
    strand = .40 * s1 + .35 * s2 + .35 * s3
    top = smoothstep(1.690, 1.752, z)                                   # dégradé : la peau transparaît sur les côtés
    hm = smoothstep(-.004, .011 - .005 * top, hh + .0050 * s2 + .0040 * s3 + .002 * n2) * (~e)
    dens = np.clip(hm * (.34 + .64 * top + (1 - .8 * top) * (.30 * s3 + .16 * s2)), 0, 1)
    hc = mix(np.tile(C(26, 19, 16), (len(p), 1)), C(62, 45, 36), .42 + .70 * strand)
    col = mix(col, hc, dens)
    # --- cavités et occlusion légère
    col *= (1 - np.clip(cav * 1.5, 0, .28) + np.clip(-cav * .5, 0, .06))[:, None]; col *= (.78 + .22 * smoothstep(0, .75, A))[:, None]
    col = mix(col, C(46, 18, 18), .95 * inm)
    # --- rugosité : zones humides au front, nez, torse
    ro = .56 + .06 * n1 + .05 * n3; wet = .10 * bump(z, 1.74, .03) * front + .10 * np.exp(-((ax) ** 2 + (z - 1.655) ** 2) / (2 * .014 ** 2)) * front + .07 * bump(z, 1.30, .09) * (ax < .2)
    ro = ro - wet; ro = ro + (.36 - ro) * lip; ro = ro + (.62 - ro) * dens; ro = ro + (.66 - ro) * beard * .4; ro = ro + (.95 - ro) * np.clip(inm + lip * bump(z, mz, .0016), 0, 1)
    # --- relief fin : pores, mèches, veines, stries de peau
    pore = np.minimum(noise(p, 900, 1.5), 0) * .00005 * (1 + 1.2 * head) + noise(p, 420, 6.0) * .00005
    hgt = pore * (1 - dens) + dens * strand * (.00015 + .0008 * top) + vein * .00075 + brow * .00025 * hs + lip * .00010 * noise(p, (900, 60, 60), 3.0)
    # --- yeux
    for k, c in enumerate(ey[:2]):
        s = e & (np.sign(x) == np.sign(c[0])); q = p[s] - c; t = np.arctan2(np.hypot(q[:, 0], q[:, 2]), -q[:, 1]); a = np.arctan2(q[:, 2], q[:, 0]); d = np.stack([np.cos(a), np.sin(a), t * 2], 1)
        fib = noise(d, 9, 1.0) * .5 + noise(d, 22, 4.0) * .5; IR, PU = .455, .165
        sc = np.tile(C(200, 190, 182), (s.sum(), 1)); sc = mix(sc, C(196, 128, 114), smoothstep(.62, 1.25, t) * (.55 + .5 * fib)); sc = mix(sc, C(188, 92, 84), .30 * smoothstep(.86, .97, 1 - np.abs(noise(d, 7, 9.0))) * smoothstep(.5, .9, t))
        ir = mix(np.tile(C(84, 54, 32), (s.sum(), 1)), C(140, 96, 54), .5 + .8 * fib); ir = mix(ir, C(156, 110, 62), .55 * bump(t, PU + .06, .04)); ir = mix(ir, C(26, 18, 14), smoothstep(IR - .10, IR, t))
        cc = mix(sc, ir, smoothstep(IR + .025, IR - .015, t)); cc = mix(cc, C(8, 6, 6), smoothstep(PU + .02, PU - .012, t))
        cc *= (1 - .55 * smoothstep(.0030, .0085, q[:, 2]) - .15 * smoothstep(-.005, -.009, q[:, 2]))[:, None]
        col[s] = cc; ro[s] = .10; hgt[s] = 0
    img = lambda v: (lambda b: (b.__setitem__(m, v), b)[1])(np.zeros(m.shape + ((v.shape[1],) if v.ndim > 1 else ()), np.float32))
    N[img(inm.astype(np.float32)) > .5] = (.5, .5, 1)                     # normales bakées aberrantes entre les lèvres
    H = img(hgt); save("fighter_001_body_albedo", dilate(img(col), m), True)
    nn = np.where(m[..., None], detail_normal(N, H, mpp, m), .5); nn[~m] = (.5, .5, 1); nd = dilate(nn, m); save("fighter_001_body_normal", nd, False)
    A = np.where(e, .55 + .45 * A, A); orm = np.stack([.25 + .75 * smoothstep(0, .9, A), ro, np.zeros_like(ro)], 1); save("fighter_001_body_orm", dilate(img(orm), m)[::1, ::1], False)
    print("TEX corps ok", int(m.sum()), "texels")


def do_shorts():
    P = load("shorts_pos"); m = np.abs(P).sum(-1) > 1e-6; N = load("shorts_normal"); ao = load_ao("shorts", m)
    N = fill(N, N[..., 2] > .53, m); mpp = texel_size(P, m); p = P[m]; x, y, z = p.T; ax = np.abs(x); A = ao[m]
    v, u = [q[m] for q in np.mgrid[0:m.shape[0], 0:m.shape[1]]]
    n1, n2 = fbm(p, 20, 3), fbm(p, 120, 2, 4.0)
    col = np.tile(C(44, 47, 53), (len(p), 1)) * (1 + .06 * n1 + .06 * n2)[:, None]
    cyl = -.022; ang = np.arctan2(y - cyl, ax - .10); panel = smoothstep(.36, .345, np.abs(ang)) * smoothstep(.976, .972, z)
    col = mix(col, C(116, 120, 128) , panel * (.95 + .1 * n2)); piping = bump(np.abs(ang), .3525, .012) * (z < .974); col = mix(col, C(22, 23, 26), .8 * piping)
    seam = 1.022 - .042 + .010 * smoothstep(-.10, .08, y); belt = smoothstep(seam - .001, seam + .001, z); col = mix(col, C(30, 32, 36), belt); rib = np.sin(z * 2 * np.pi / .0036)
    hz = .632 + .016 * smoothstep(.2, 1, (ax - .128) / np.maximum(np.hypot(ax - .128, y + .022), 1e-4))
    st = lambda d: bump(d, 0, .0007) * (np.sin((np.where(np.abs(d) < .01, ang, 0)) * 150) > -.3)
    stitch = np.maximum(st(z - seam + .006), st(z - (P[..., 2][m].min() + .018 + (hz - .632)))); col = mix(col, C(150, 152, 158), .55 * stitch)
    weave = np.sin(u * 2 * np.pi / 4) * np.sin(v * 2 * np.pi / 4)
    ro = .78 + .05 * n2 - .08 * panel; hgt = .00005 * weave + .00012 * rib * belt - .0004 * piping + .0002 * stitch
    col *= (.72 + .28 * smoothstep(0, .8, A))[:, None]
    img = lambda q: (lambda b: (b.__setitem__(m, q), b)[1])(np.zeros(m.shape + ((q.shape[1],) if q.ndim > 1 else ()), np.float32))
    save("fighter_001_shorts_albedo", dilate(img(col), m), True); nn = np.where(m[..., None], detail_normal(N, img(hgt), mpp, m), .5); nn[~m] = (.5, .5, 1); save("fighter_001_shorts_normal", dilate(nn, m), False)
    save("fighter_001_shorts_orm", dilate(img(np.stack([.25 + .75 * smoothstep(0, .9, A), ro, np.zeros_like(ro)], 1)), m), False); print("TEX short ok")


if ONLY in ("all", "body"): do_body()
if ONLY in ("all", "shorts"): do_shorts()
