"""Squelette de fighter_001 : positions d'articulations (m) mesurées sur le maillage, côté gauche (x > 0).

Noms = SkeletonProfileHumanoid de Godot (recible les animations humanoïdes sans plugin).
Convention des axes : Y le long de l'os, +X = FLEXION sur tous les os (coude, genou, doigts, hanche, colonne...).
"""
import numpy as np

V = lambda *a: np.array(a, float)
FWD, BACK, UP, DOWN = V(0, -1, 0), V(0, 1, 0), V(0, 0, 1), V(0, 0, -1)

# nom: (parent, tête, queue, direction de flexion)
CENTER = {
    "Root":       (None,         V(0, 0, 0),          V(0, .15, 0),         UP),
    "Hips":       ("Root",       V(0, .004, .950),    V(0, .012, 1.040),    FWD),
    "Spine":      ("Hips",       V(0, .012, 1.040),   V(0, .018, 1.150),    FWD),
    "Chest":      ("Spine",      V(0, .018, 1.150),   V(0, .028, 1.285),    FWD),
    "UpperChest": ("Chest",      V(0, .028, 1.285),   V(0, .034, 1.462),    FWD),
    "Neck":       ("UpperChest", V(0, .034, 1.462),   V(0, -.014, 1.600),   FWD),
    "Head":       ("Neck",       V(0, -.014, 1.600),  V(0, -.030, 1.790),   FWD),
}

J = dict(  # articulations gauches
    clav=V(.022, -.022, 1.432), shoulder=V(.192, .014, 1.402), elbow=V(.321, .012, 1.160), wrist=V(.404, -.068, .950),
    hip=V(.092, -.010, .932), knee=V(.140, .018, .505), ankle=V(.187, .054, .085), ball=V(.246, -.076, .022), toe=V(.270, -.140, .018),
)
# doigts : [base, articulation 2, articulation 3, bout] ; base des doigts longs recalée dans l'épaisseur de la main par 08_rig.py
FINGERS = {
    "Thumb":  [V(.401, -.100, .930), V(.399, -.1470, .8970), V(.402, -.1715, .8750), V(.3985, -.1859, .8608)],
    "Index":  [V(.440, -.1270, .8730), V(.4553, -.1574, .8400), V(.4565, -.1709, .8155), V(.4565, -.1803, .7975)],
    "Middle": [V(.4470, -.1115, .8640), V(.4672, -.1346, .8190), V(.4680, -.1467, .7911), V(.4653, -.1547, .7725)],
    "Ring":   [V(.4460, -.0850, .8580), V(.4667, -.1044, .8138), V(.4647, -.1132, .7873), V(.4619, -.1141, .7678)],
    "Little": [V(.4380, -.0690, .8610), V(.4570, -.0670, .8140), V(.4601, -.0664, .7930), V(.4593, -.0643, .7762)],
}
SEG = {"Thumb": ("Metacarpal", "Proximal", "Distal")}
DEF_SEG = ("Proximal", "Intermediate", "Distal")
KNEE_BACK = V(-.16, .98, 0)      # le genou plie vers l'arrière, axe ouvert d'environ 10 degrés comme le pied


# Os de torsion : n'ont pas d'animation propre, ils recopient une fraction de la rotation axiale (axe Y) d'un autre os.
# Sans pilotage ils restent neutres : le personnage reste correct, seulement moins beau dans les rotations extrêmes.
TWIST_UPPER = -.65   # UpperArmTwist = -65 % de la torsion de UpperArm (l'épaule n'en garde que 35 %)
TWIST_LOWER = .50    # LowerArmTwist = 50 % de la torsion de Hand


def unit(v):
    return v / np.linalg.norm(v)


def left_bones(J=J, FINGERS=FINGERS):
    """Os gauches : nom -> (parent, tête, queue, direction de flexion)."""
    u, f = unit(J["elbow"] - J["shoulder"]), unit(J["wrist"] - J["elbow"])
    flex = unit(f - f.dot(u) * u)                                  # plan naturel du coude déjà présent dans la pose
    mid = FINGERS["Middle"][0]; hy = unit(mid - J["wrist"]); across = unit(FINGERS["Index"][0] - FINGERS["Little"][0])
    palm = unit(np.cross(across, hy)); palm = palm if palm[0] < 0 else -palm   # la paume regarde la cuisse
    tw = J["elbow"] + .52 * (J["wrist"] - J["elbow"])
    b = {
        "Shoulder": ("UpperChest", J["clav"], J["shoulder"], UP),
        "UpperArm": ("Shoulder", J["shoulder"], J["elbow"], flex),
        "UpperArmTwist": ("UpperArm", J["shoulder"], J["shoulder"] + .45 * (J["elbow"] - J["shoulder"]), flex),
        "LowerArm": ("UpperArm", J["elbow"], J["wrist"], flex),
        "LowerArmTwist": ("LowerArm", tw, J["wrist"], flex),
        "Hand": ("LowerArm", J["wrist"], mid, palm),
        "UpperLeg": ("Hips", J["hip"], J["knee"], FWD),
        "LowerLeg": ("UpperLeg", J["knee"], J["ankle"], KNEE_BACK),
        "Foot": ("LowerLeg", J["ankle"], J["ball"], UP),
        "Toes": ("Foot", J["ball"], J["toe"], UP),
    }
    for n, p in FINGERS.items():
        par = "Hand"
        bend = palm if n != "Thumb" else unit(palm * .55 + unit(FINGERS["Little"][0] - p[1]) * .85)   # le pouce se ferme vers l'auriculaire
        for i, s in enumerate(SEG.get(n, DEF_SEG)):
            b[n + s] = (par, p[i], p[i + 1], bend); par = n + s
    return b
