"""Double Python exact de fighter_001_deform.gdshaderinc : sert à mesurer (volume, plis, pénétrations) hors de Godot."""
import numpy as np
from f001_common import smoothstep

BULGE = .20


def deform(p0, n0, tis, impacts=(), muscle=None):
    """tis : (n, 6) souplesse, poids, groupe, bras, jambe. impacts : dict(q, dir, depth, R, ripple, phase, arm, leg)."""
    p = p0.copy()
    if muscle is not None: m = muscle[tis[:, 2].astype(int)]; p += (m[:, :3] + n0 * m[:, 3:]) * tis[:, 1:2]
    for i in impacts:
        d = p0 - i["q"]; r = np.linalg.norm(d, axis=1) + 1e-5; x = r / i["R"]; B = np.array(i["dir"], float); B = B / np.linalg.norm(B)
        k = tis[:, 0] * np.clip(1 - np.abs(tis[:, 3] - i.get("arm", 0)) - np.abs(tis[:, 4] - i.get("leg", 0)), 0, 1) * (x <= 2.6)
        face = smoothstep(-.10, .45, -(n0 @ B)); face += (1 - face) * i.get("wrap", 0); phi = np.maximum(1 - x * x, 0) ** 2; ring = np.exp(-.5 * ((x - 1.15) / .24) ** 2)
        p += B * (i["depth"] * k * face * (phi - BULGE * ring))[:, None] + n0 * (i.get("ripple", 0) * k * np.exp(-.9 * x) * np.sin(5.2 * x - i.get("phase", 0)))[:, None]
    return p
