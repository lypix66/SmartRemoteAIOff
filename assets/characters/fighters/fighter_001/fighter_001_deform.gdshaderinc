// Déformation locale des tissus de fighter_001 (étape E). Double de contrôle en Python : scripts/f001_deform.py
// Repère : celui du Skeleton3D (Godot fournit VERTEX déjà déformé par le squelette).
const int MAX_IMPACTS = 4;
const float BULGE = 0.20;              // part du tissu chassée en bourrelet autour du creux

uniform vec4 muscle[16];               // xyz : décalage d'inertie (m) ; w : gonflement (m)
uniform int impact_count = 0;          // 0 = aucun calcul d'impact
uniform vec4 impact_a[MAX_IMPACTS];    // xyz : point de contact ; w : rayon (m)
uniform vec4 impact_b[MAX_IMPACTS];    // xyz : direction x profondeur (m) ; w : amplitude de l'onde (m)
uniform vec4 impact_c[MAX_IMPACTS];    // x : phase de l'onde ; y : bras (-1..1) ; z : jambe (-1..1) ; w : enveloppement

// tissue = (souplesse, poids musculaire), info = (groupe, bras, jambe, -)
void deform_tissue(inout vec3 p, inout vec3 n, inout vec3 t, vec2 tissue, vec4 info, out float tension) {
	vec4 m = muscle[int(info.x + 0.5)];
	tension = clamp(m.w * 100.0, 0.0, 1.0) * tissue.y;
	vec3 p0 = p; vec3 n0 = n; vec3 grad = vec3(0.0);
	p += (m.xyz + n0 * m.w) * tissue.y;
	for (int i = 0; i < impact_count; i++) {
		vec3 d = p0 - impact_a[i].xyz; float r = length(d) + 1e-5; float R = impact_a[i].w; float x = r / R;
		if (x > 2.6) { continue; }
		vec3 dir = impact_b[i].xyz; float depth = length(dir) + 1e-6;
		float same = clamp(1.0 - abs(info.y - impact_c[i].y) - abs(info.z - impact_c[i].z), 0.0, 1.0);   // le poing devant le ventre ne se creuse pas avec lui
		float k = tissue.x * same;
		float face = mix(smoothstep(-0.10, 0.45, -dot(n0, dir) / depth), 1.0, impact_c[i].w);               // membre fin : seul le côté frappé se comprime
		float u = max(1.0 - x * x, 0.0); float phi = u * u; float dphi = -4.0 * x * u / R;
		float e = (x - 1.15) / 0.24; float ring = exp(-0.5 * e * e); float dring = -e / (0.24 * R) * ring;
		p += dir * (k * face * (phi - BULGE * ring));
		grad += d / r * ((dphi - BULGE * dring) * k * face * dot(dir, n0));
		float w = impact_b[i].w * k * exp(-0.9 * x); float a = 5.2 * x - impact_c[i].x;                     // onde qui s'éloigne du point d'impact
		p += n0 * (w * sin(a)); grad += d / r * (w * 5.2 / R * cos(a));
	}
	n = normalize(n0 - (grad - n0 * dot(grad, n0)));
	t = normalize(t - n * dot(t, n));
}
