"""Carte des tissus de fighter_001 : souplesse, groupes musculaires, appartenance aux membres (étape E).

Tout est fonction de la position de repos (m), de la normale et des poids d'os : la même carte sert au corps, au short et au corps de contrôle.
"""
import numpy as np
from f001_common import smoothstep

# groupe musculaire : (centre côté gauche, rayons de l'ellipsoïde, normale privilégiée ou None, os d'ancrage, gonflement max m)
GROUPS = [
    ("Pec",     (.088, -.140, 1.325), (.105, .075, .075), (0, -1, 0),  "UpperChest", .0075),
    ("Biceps",  (.262, -.018, 1.265), (.070, .060, .095), (.0, -1, 0), "UpperArm",   .0125),
    ("Triceps", (.262, .050, 1.275),  (.070, .055, .100), (0, 1, 0),   "UpperArm",   .0080),
    ("Delt",    (.225, .010, 1.420),  (.075, .080, .070), None,        "Shoulder",   .0050),
    ("Quad",    (.128, -.075, .700),  (.110, .085, .150), (0, -1, 0),  "UpperLeg",   .0100),
    ("Ham",     (.128, .060, .700),   (.110, .080, .150), (0, 1, 0),   "UpperLeg",   .0070),
    ("Calf",    (.170, .105, .345),   (.075, .075, .115), (0, 1, 0),   "LowerLeg",   .0100),
]
ABS = ("Abs", (0, -.140, 1.110), (.115, .080, .125), (0, -1, 0), "Spine", .0045)
NAMES = ["Abs"] + [s + g[0] for g in GROUPS for s in ("Left", "Right")]          # identifiant = rang dans cette liste (0..14)

# souplesse : (centre, rayons, valeur, normale privilégiée) ; symétrique, la plus forte l'emporte
SOFT = [
    ((.00, -.140, 1.100), (.150, .130, .130), 1.00, None),          # ventre
    ((.120, -.040, 1.110), (.100, .130, .110), .85, None),          # flancs, foie, rate
    ((.090, .070, 1.080), (.110, .080, .110), .55, None),           # lombaires
    ((.088, -.140, 1.325), (.115, .085, .085), .60, (0, -1, 0)),    # pectoraux
    ((.130, -.040, 1.240), (.100, .150, .080), .40, None),          # côtes
    ((.090, .100, 1.330), (.130, .080, .130), .35, None),           # haut du dos
    ((.090, .090, .880), (.140, .110, .110), .90, None),            # fessiers
    ((.128, -.010, .695), (.130, .150, .165), .75, None),           # cuisses
    ((.170, .110, .350), (.085, .080, .130), .65, (0, 1, 0)),       # mollets
    ((.225, .010, 1.420), (.085, .100, .080), .40, None),           # épaules
    ((.262, .010, 1.270), (.085, .100, .110), .55, None),           # bras
    ((.350, -.010, 1.080), (.080, .080, .080), .35, None),          # avant-bras
    ((.00, -.030, 1.510), (.080, .090, .060), .50, None),           # cou
    ((.050, -.120, 1.628), (.030, .045, .034), .70, None),          # joues
    ((.000, -.150, 1.607), (.040, .035, .016), .65, None),          # lèvres
    ((.000, -.165, 1.652), (.018, .030, .018), .45, None),          # nez
    ((.060, -.090, 1.595), (.030, .050, .025), .40, None),          # mâchoire
]
# impact à pleine force par zone de hurtbox : (rayon m, profondeur m pour une souplesse de 1, enveloppement 0..1)
IMPACTS = {
    "Head":     (0.060, 0.022, 0.9),
    "Neck":     (0.055, 0.018, 0.7),
    "Torso":    (0.105, 0.042, 0.8),
    "Abdomen":  (0.120, 0.052, 0.7),
    "Pelvis":   (0.105, 0.045, 0.6),
    "Shoulder": (0.075, 0.035, 0.0),
    "UpperArm": (0.065, 0.030, 0.0),
    "Forearm":  (0.055, 0.025, 0.0),
    "Hand":     (0.040, 0.010, 0.0),
    "Thigh":    (0.100, 0.045, 0.0),
    "Knee":     (0.055, 0.020, 0.0),
    "Shin":     (0.060, 0.030, 0.0),
    "Foot":     (0.045, 0.010, 0.0),
}
BONE_HARD = .06                                                     # crâne, tibia, main, pied, genou, coude


def _blob(c, ctr, rad, n=None, no=None, lo=1.15, hi=.35):
    d = np.sqrt((((c - np.array(ctr)) / np.array(rad)) ** 2).sum(1)); m = smoothstep(lo, hi, d)
    return m if n is None else m * smoothstep(-.15, .45, no @ np.array(n, float))


def tissues(c, no, arm, leg):
    """c, no : positions et normales de repos ; arm, leg : somme des poids gauche - droite. Renvoie un tableau (n, 6)."""
    x = np.column_stack([np.abs(c[:, 0]), c[:, 1], c[:, 2]])
    nx = np.column_stack([no[:, 0] * np.where(c[:, 0] < 0, -1, 1), no[:, 1], no[:, 2]])
    soft = np.full(len(c), BONE_HARD)
    for ctr, rad, v, n in SOFT: soft = np.maximum(soft, v * _blob(x, ctr, rad, n, nx, 1.12, .55))      # plateau large : pas de creux dur entre deux zones molles
    shin = smoothstep(.12, .20, c[:, 2]) * smoothstep(.47, .42, c[:, 2]) * smoothstep(.2, -.5, nx[:, 1]); soft = soft * (1 - .85 * shin) + .05 * shin
    M = np.zeros((len(c), len(NAMES))); M[:, 0] = _blob(x, ABS[1], ABS[2], ABS[3], nx)
    for i, g in enumerate(GROUPS):
        b = _blob(x, g[1], g[2], g[3], nx)
        M[:, 1 + 2 * i] = b * (c[:, 0] > 0); M[:, 2 + 2 * i] = b * (c[:, 0] < 0)
    s = np.sort(M, 1); gid = M.argmax(1); w = s[:, -1] - s[:, -2]                     # nul à la frontière de deux groupes : aucune cassure
    return np.column_stack([soft, w, gid, np.clip(arm, -1, 1), np.clip(leg, -1, 1), np.zeros(len(c))])
