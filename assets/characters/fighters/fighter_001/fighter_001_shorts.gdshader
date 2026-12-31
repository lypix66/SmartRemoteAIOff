shader_type spatial;
render_mode blend_mix, depth_draw_opaque, cull_disabled, diffuse_burley, specular_schlick_ggx;
// Même rendu que le matériau standard importé du GLB, plus la déformation des tissus.
#include "fighter_001_deform.gdshaderinc"
uniform sampler2D albedo_tex : source_color, filter_linear_mipmap, repeat_enable;
uniform sampler2D normal_tex : hint_roughness_normal, filter_linear_mipmap, repeat_enable;
uniform sampler2D orm_tex : hint_default_white, filter_linear_mipmap, repeat_enable;
varying float v_tension;

void vertex() {
	float side = dot(cross(NORMAL, TANGENT), BINORMAL) < 0.0 ? -1.0 : 1.0;
	float tension;
	deform_tissue(VERTEX, NORMAL, TANGENT, UV2, CUSTOM0, tension);
	v_tension = tension;
	BINORMAL = cross(NORMAL, TANGENT) * side;
}

void fragment() {
	vec3 orm = texture(orm_tex, UV).rgb;
	ALBEDO = texture(albedo_tex, UV).rgb;
	AO = orm.r; ROUGHNESS = orm.g; METALLIC = orm.b;
	NORMAL_MAP = texture(normal_tex, UV).xyz;
	NORMAL_MAP_DEPTH = 1.0 + 0.6 * v_tension;   // un muscle contracté se dessine davantage
}
