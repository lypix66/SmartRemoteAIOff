"""Poses de combat de contrôle (étape C). Ce ne sont PAS des animations de jeu : elles servent à éprouver les poids."""
import math
import bpy
import numpy as np
from mathutils import Matrix, Vector
from f001_skeleton import TWIST_LOWER, TWIST_UPPER

N = lambda *v: Vector(v).normalized()


class Poser:
    def __init__(self, rig):
        self.rig = rig; self.b = rig.pose.bones; self.rest = {b.name: b.matrix_local.copy() for b in rig.data.bones}

    def up(self): bpy.context.view_layer.update()

    def reset(self):
        for p in self.b: p.rotation_mode = "QUATERNION"; p.matrix_basis = Matrix()
        self.up()

    def local(self, n, flex=0, twist=0, side=0):
        self.b[n].rotation_quaternion = (Matrix.Rotation(math.radians(twist), 3, "Y") @ Matrix.Rotation(math.radians(side), 3, "Z") @ Matrix.Rotation(math.radians(flex), 3, "X")).to_quaternion(); self.up()

    def hips(self, dz=0, dy=0, dx=0, rx=0, ry=0, rz=0):
        """rx = bascule avant, ry = inclinaison latérale, rz = rotation (degrés, axes du monde)."""
        m = self.rest["Hips"]; r = Matrix.Rotation(math.radians(rz), 4, "Z") @ Matrix.Rotation(math.radians(ry), 4, "Y") @ Matrix.Rotation(math.radians(rx), 4, "X")
        t = m.translation + Vector((dx, dy, dz)); self.b["Hips"].matrix = Matrix.Translation(t) @ r @ m.to_3x3().to_4x4(); self.up()

    def spine(self, flex=0, twist=0, side=0):
        for n, k in (("Spine", .30), ("Chest", .35), ("UpperChest", .35)): self.local(n, flex * k, twist * k, side * k)

    def neck(self, flex=0, twist=0, side=0): self.local("Neck", flex * .45, twist * .4, side * .5); self.local("Head", flex * .55, twist * .6, side * .5)

    @staticmethod
    def frame(y, x):
        y = y.normalized(); x = (x - y * x.dot(y)).normalized(); return Matrix((x, y, x.cross(y))).transposed()

    def limb(self, a, b, u, f, hinge=None):
        """Chaîne à 2 os : la charnière du second os impose la rotation axiale du premier, comme un vrai membre."""
        u, f = u.normalized(), f.normalized(); h = hinge or u.cross(f); ra, rb = self.rest[a].to_3x3(), self.rest[b].to_3x3(); hx = rb.col[0]
        for n, r, d in ((a, ra, u), (b, rb, f)):
            R = self.frame(d, h) @ self.frame(r.col[1], hx).transposed() @ r
            self.b[n].matrix = Matrix.Translation(self.b[n].head) @ R.to_4x4(); self.up()

    def arm(self, s, u, f, hinge=None, clav=(0, 0), hand=None, palm=None):
        sg = 1 if s == "Left" else -1; self.local(s + "Shoulder", clav[0], 0, sg * clav[1]); self.limb(s + "UpperArm", s + "LowerArm", u, f, hinge)
        if palm:
            n = s + "Hand"; y = (hand or f).normalized(); z = (palm - y * palm.dot(y)).normalized(); R = Matrix((y.cross(z), y, z)).transposed()
            self.b[n].matrix = Matrix.Translation(self.b[n].head) @ R.to_4x4(); self.up()
        self.twist(s)

    def axial(self, n):
        q = self.b[n].matrix_basis.to_quaternion(); a = 2 * math.atan2(q.y, q.w); return (a + math.pi) % (2 * math.pi) - math.pi

    def twist(self, s):
        """Pilotage des os de torsion (dans Godot : SkeletonModifier3D natif)."""
        for dst, src, k in (("UpperArmTwist", "UpperArm", TWIST_UPPER), ("LowerArmTwist", "Hand", TWIST_LOWER)):
            self.b[s + dst].rotation_quaternion = Matrix.Rotation(self.axial(s + src) * k, 3, "Y").to_quaternion()
        self.up()

    def leg_k(self, s, u, knee, bend, foot=0):
        """Cuisse u, rotule orientée vers knee, genou plié de bend degrés : pas de rotation de hanche impossible."""
        u = u.normalized(); k = (knee - u * knee.dot(u)).normalized(); a = math.radians(max(bend, 1)); self.limb(s + "UpperLeg", s + "LowerLeg", u, u * math.cos(a) - k * math.sin(a)); self.local(s + "Foot", foot)

    def leg(self, s, u, f, foot=0): self.limb(s + "UpperLeg", s + "LowerLeg", u, f); self.local(s + "Foot", foot)

    def fist(self, s, k=1.0):
        for n, a in (("Index", (78, 98, 62)), ("Middle", (82, 100, 62)), ("Ring", (84, 100, 62)), ("Little", (86, 98, 60))):
            for q, d in zip(("Proximal", "Intermediate", "Distal"), a): self.local(s + n + q, d * k)
        for q, d in zip(("Metacarpal", "Proximal", "Distal"), (22, 40, 55)): self.local(s + "Thumb" + q, d * k)

    def guard(self, s, k=1.0):
        sg = 1 if s == "Left" else -1
        self.arm(s, N(sg * .30, -.42, -.85), N(-sg * .22, -.42, .88), clav=(6, 6), palm=N(-sg, .15, 0)); self.fist(s)

    def stance(self, drop=-.07):
        self.leg("Left", N(.10, -.42, -.90), N(.05, .22, -.97), 6); self.leg("Right", N(-.18, .02, -.98), N(-.10, .50, -.86), 14)


def garde(p): p.hips(-.07, rz=-22, rx=6); p.spine(14, 4); p.neck(6, 16); p.stance(); p.guard("Left"); p.guard("Right")
def direct(p): p.hips(-.07, dy=-.05, rz=28, rx=8); p.spine(10, 26); p.neck(4, -44); p.stance(); p.guard("Left"); p.arm("Right", N(.10, -.99, .06), N(.10, -.99, .04), hinge=N(-.55, 0, .85), clav=(6, 24), palm=N(0, 0, -1)); p.fist("Right")
def crochet(p): p.hips(-.08, rz=-38, rx=6); p.spine(8, -22); p.neck(4, 48); p.stance(); p.guard("Right"); p.arm("Left", N(.72, -.68, .10), N(-.62, -.78, .08), clav=(8, 14), palm=N(-.3, .3, -1)); p.fist("Left")
def high_kick(p): p.hips(-.01, rz=-35, ry=-38, rx=-6); p.spine(8, 10, 12); p.neck(4, 24); p.leg("Right", N(-.06, .02, -1), N(-.04, .10, -.99), 4); p.leg_k("Left", N(.66, -.52, .54), N(-.50, -.80, .10), 14, -34); p.guard("Right"); p.arm("Left", N(.60, .45, -.66), N(.72, .02, -.69), clav=(0, -8), palm=N(-.3, .9, .1)); p.fist("Left")
def genou(p): p.hips(.02, rx=-14); p.spine(20); p.neck(8); p.leg("Left", N(.02, .10, -.99), N(.02, .16, -.98), 4); p.leg("Right", N(-.04, -.90, .42), N(-.02, .42, -.90), -30); [p.arm(s, N(g * .22, -.80, .30), N(-g * .20, -.72, .42), clav=(8, 14), palm=N(-g * .4, 0, -1)) for s, g in (("Left", 1), ("Right", -1))]; p.fist("Left", .5); p.fist("Right", .5)
def accroupi(p): p.hips(-.47, dy=.10, rx=32); p.spine(20); p.neck(-26); p.leg("Left", N(.50, -.86, .06), N(-.04, .50, -.87), 26); p.leg("Right", N(-.50, -.86, .06), N(.04, .50, -.87), 26); p.guard("Left"); p.guard("Right")
def bras_leves(p): p.spine(-10); p.neck(-10); [p.arm(s, N(g * .34, -.08, .94), N(g * .06, -.16, .98), clav=(30, 0), palm=N(-g, -.5, 0)) for s, g in (("Left", 1), ("Right", -1))]; p.fist("Left"); p.fist("Right")
def corps_plie(p): p.hips(-.05, dy=.06, rx=16); p.spine(52, 6, 8); p.neck(22); p.stance(); [p.arm(s, N(g * .25, -.35, -.90), N(-g * .72, -.62, -.10), clav=(0, 12), palm=N(-.1 * g, 1, 0)) for s, g in (("Left", 1), ("Right", -1))]
def torsion(p): p.spine(-14, 48, 6); p.neck(-6, 30); [p.arm(s, N(g * .85, -.10, -.50), N(g * .85, -.40, -.30), clav=(0, 0), palm=N(0, -.3, -1)) for s, g in (("Left", 1), ("Right", -1))]
def tete_percutee(p): p.hips(rz=10); p.spine(-10, 14, -6); p.neck(-34, 48, -20); p.stance(); p.guard("Left"); p.arm("Right", N(-.45, .10, -.88), N(-.35, -.45, -.82), clav=(0, -6), palm=N(.8, .3, 0))

POSES = dict(garde=garde, direct=direct, crochet=crochet, high_kick=high_kick, genou=genou, accroupi=accroupi, bras_leves=bras_leves, corps_plie=corps_plie, torsion=torsion, tete_percutee=tete_percutee)
