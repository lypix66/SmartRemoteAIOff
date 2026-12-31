extends SkeletonModifier3D
## Réactions physiques de fighter_001 : à placer comme enfant direct du Skeleton3D. Ne contient AUCUNE règle de combat.
## - impact()  : creuse les tissus au point de contact, fait partir la tête ou plier le buste, fait trembler les muscles
## - flex()    : contracte un groupe musculaire ; brace() : gainage général (les coups s'enfoncent moins)
## Tout s'ajoute à l'animation en cours et revient seul à zéro.

const Tissue := preload("fighter_001_tissue.gd")
const SKIN := preload("fighter_001_skin.gdshader")
const SHORTS := preload("fighter_001_shorts.gdshader")
const MAX_IMPACTS := 4

@export_range(0, 2) var dent_scale := 1.0      ## profondeur des creux
@export_range(0, 2) var jiggle_scale := 1.0    ## tremblement des muscles (inertie)
@export_range(0, 2) var recoil_scale := 1.0    ## recul de la tête et du buste
@export var auto_flex := true                  ## contraction automatique selon la pose

var _mats: Array[ShaderMaterial] = []
var _impacts: Array[Dictionary] = []
var _bones := {}
var _x: PackedVector3Array; var _v: PackedVector3Array; var _p: PackedVector3Array   # inertie des muscles (repère monde)
var _flex: PackedFloat32Array; var _want: PackedFloat32Array
var _brace := 0.0; var _ready_springs := false; var _awake := false
var _head := Vector3.ZERO; var _head_v := Vector3.ZERO; var _trunk := Vector3.ZERO; var _trunk_v := Vector3.ZERO   # angle x axe (rad, repère du squelette)
var _rest := {}

func _ready() -> void:
	var n := Tissue.MUSCLES.size(); _x.resize(n); _v.resize(n); _p.resize(n); _flex.resize(n); _want.resize(n)
	var sk := get_skeleton()
	if sk == null: push_error("fighter_001_reaction : doit etre enfant d'un Skeleton3D"); return
	for m in Tissue.MUSCLES: _bone(m[1])
	for s in ["Left", "Right"]: for b in ["UpperArm", "LowerArm", "UpperLeg", "LowerLeg", "Foot"]: _bone(s + b)
	for b in ["Hips", "Spine", "Chest", "UpperChest", "Neck", "Head"]: _bone(b)
	for i in sk.get_bone_count(): _rest[i] = sk.get_bone_rest(i).basis.get_rotation_quaternion()
	for c in sk.get_children():      # le matériau standard du GLB est remplacé par son équivalent déformable, propre à ce combattant
		if c is MeshInstance3D and c.mesh.surface_get_material(0) is BaseMaterial3D:
			var b: BaseMaterial3D = c.mesh.surface_get_material(0); var m := ShaderMaterial.new(); m.shader = SHORTS if b.cull_mode == BaseMaterial3D.CULL_DISABLED else SKIN
			m.set_shader_parameter(&"albedo_tex", b.albedo_texture); m.set_shader_parameter(&"normal_tex", b.normal_texture); m.set_shader_parameter(&"orm_tex", b.roughness_texture)
			c.set_surface_override_material(0, m); _mats.append(m)
	_push(true)

## Encaisse un coup. hurtbox : zone touchée (Area3D de fighter_001_volumes) ; point et direction en coordonnées du monde ; strength de 0 à 1.
func impact(hurtbox: Area3D, point: Vector3, direction: Vector3, strength := 1.0) -> void:
	impact_bone((hurtbox.get_parent() as BoneAttachment3D).bone_name, hurtbox.get_meta(&"zone"), point, direction, strength)

## Point de contact estimé : sur la hurtbox, au plus près du centre de la hitbox.
static func contact_point(hitbox: Area3D, hurtbox: Area3D) -> Vector3:
	var c := (hitbox.get_node(^"Shape1") as Node3D).global_position; var best := c; var bd := INF
	for s: CollisionShape3D in hurtbox.get_children():
		var k: CapsuleShape3D = s.shape; var h := k.height * .5 - k.radius; var l := s.global_transform.affine_inverse() * c
		var a := Vector3(0, clampf(l.y, -h, h), 0); var q := s.global_transform * (a + (l - a).normalized() * k.radius); var d := q.distance_to(c)
		if d < bd: bd = d; best = q
	return best

func impact_bone(bone: StringName, zone: StringName, point: Vector3, direction: Vector3, strength := 1.0) -> void:
	var sk := get_skeleton(); var b := _bone(bone); if b < 0 or direction.is_zero_approx(): return
	strength = clampf(strength, 0, 1); var inv := sk.global_transform.affine_inverse(); var q := inv * point; var d := (inv.basis * direction).normalized()
	var z: Vector3 = Tissue.IMPACTS.get(zone, Tissue.IMPACTS[&"Torso"]); var bp := sk.get_bone_global_pose(b).affine_inverse()
	var arm := 0.0; var leg := 0.0; var s := 1.0 if bone.begins_with("Left") else -1.0 if bone.begins_with("Right") else 0.0
	if "Arm" in bone or "Hand" in bone: arm = s
	elif "Leg" in bone or "Foot" in bone: leg = s
	if _impacts.size() >= MAX_IMPACTS: _impacts.pop_front()
	_impacts.append({b = b, q = bp * q, d = bp.basis * d, depth = z.y * strength * (1.0 - .55 * _brace), r = z.x, wrap = z.z, arm = arm, leg = leg, t = 0.0, s = strength})
	# muscles voisins secoués
	for i in Tissue.MUSCLES.size():
		var f := 1.0 - _p[i].distance_to(point) / .26; if f > 0: _v[i] += direction.normalized() * (1.1 * f * strength)
	# recul : moment du coup autour de la base du cou (tête) ou du bassin (buste)
	var k := strength * recoil_scale * (1.0 - .35 * _brace); var neck := sk.get_bone_global_pose(_bones[&"Neck"]).origin; var hip := sk.get_bone_global_pose(_bones[&"Spine"])
	match zone:
		&"Head", &"Neck": _head_v += (q - neck).cross(d) * (78.0 * k); _trunk_v += (q - hip.origin).cross(d) * (3.2 * k)
		&"Torso": _trunk_v += (q - hip.origin).cross(d) * (13.0 * k); _head_v -= (neck - hip.origin).cross(d) * (9.0 * k)
		&"Abdomen": _trunk_v += hip.basis.x.normalized() * (10.5 * k * (.4 + .6 * maxf(0.0, -d.dot(hip.basis.z.normalized())))) + (q + Vector3(0, .12, 0) - hip.origin).cross(d) * (6.0 * k); _head_v += hip.basis.x.normalized() * (4.0 * k)   # le corps se plie autour du poing
		&"Pelvis", &"Shoulder": _trunk_v += (q - hip.origin).cross(d) * (7.0 * k)

## Contracte un groupe (noms dans fighter_001_tissue.gd : Abs, LeftPec, RightBiceps...). 0 = relâché, 1 = contracté.
func flex(group: StringName, amount: float) -> void:
	for i in Tissue.MUSCLES.size(): if Tissue.MUSCLES[i][0] == group: _want[i] = clampf(amount, 0, 1)

## Gainage de tout le corps, de 0 à 1 : muscles tendus, creux et recul réduits.
func brace(amount: float) -> void: _brace = clampf(amount, 0, 1)

func reset() -> void:
	_impacts.clear(); _head = Vector3.ZERO; _head_v = Vector3.ZERO; _trunk = Vector3.ZERO; _trunk_v = Vector3.ZERO; _ready_springs = false; _v.fill(Vector3.ZERO)

func _bone(n: StringName) -> int:
	if not _bones.has(n): _bones[n] = get_skeleton().find_bone(n)
	return _bones[n]

func _process_modification_with_delta(delta: float) -> void:
	var sk := get_skeleton(); var dt := minf(delta, .05); if dt <= 0 or _mats.is_empty(): return
	_spring_angles(sk, dt); _muscles(sk, dt); _push(false, sk, dt)

func _spring_angles(sk: Skeleton3D, dt: float) -> void:
	if _head_v.length_squared() + _head.length_squared() + _trunk_v.length_squared() + _trunk.length_squared() < 1e-7:
		_head = Vector3.ZERO; _trunk = Vector3.ZERO; _head_v = Vector3.ZERO; _trunk_v = Vector3.ZERO; return
	var n := ceili(dt * 240.0 - .01); var h := dt / n      # pas interne fixe : même recul à 30, 60 ou 120 images par seconde
	for i in n:
		_head_v += (-_head * 190.0 - _head_v * 12.5) * h; _head += _head_v * h; _trunk_v += (-_trunk * 120.0 - _trunk_v * 12.0) * h; _trunk += _trunk_v * h
	_head = _head.limit_length(.85); _trunk = _trunk.limit_length(.60)      # butées : 49 et 34 degrés
	for j in [[&"Spine", _trunk, .30], [&"Chest", _trunk, .35], [&"UpperChest", _trunk, .35], [&"Neck", _head, .45], [&"Head", _head, .55]]:
		var a: Vector3 = j[1] * j[2]; var l := a.length(); if l < 1e-5: continue
		var b: int = _bones[j[0]]; var g := sk.get_bone_global_pose(b); g.basis = Basis(a / l, l) * g.basis; sk.set_bone_global_pose(b, g)

func _muscles(sk: Skeleton3D, dt: float) -> void:
	var gt := sk.global_transform; var au := _auto(sk) if auto_flex else PackedFloat32Array(); var tr := {}
	for i in Tissue.MUSCLES.size():
		var m: Array = Tissue.MUSCLES[i]; var b: int = _bones[m[1]]; if not tr.has(b): tr[b] = gt * sk.get_bone_global_pose(b)
		var p: Vector3 = (tr[b] as Transform3D) * (m[2] as Vector3)
		if not _ready_springs or p.distance_squared_to(_p[i]) > .16: _x[i] = p; _p[i] = p; _v[i] = Vector3.ZERO      # apparition ou téléportation
		var w := 44.0 + 20.0 * _flex[i]; var pv := (p - _p[i]) / dt; _p[i] = p      # un muscle tendu tremble plus vite et moins
		var n := ceili(dt * 120.0 - .01); var h := dt / n
		for k in n: var a := p - pv * h * (n - 1 - k); _v[i] += (-(_x[i] - a) * w * w - (_v[i] - pv) * .6 * w) * h; _x[i] += _v[i] * h
		var o := _x[i] - p; if o.length_squared() > .0009: _x[i] = p + o.limit_length(.030)
		var goal := maxf(_want[i], _brace * .8); if auto_flex: goal = maxf(goal, au[i])
		_flex[i] += (goal - _flex[i]) * (1.0 - exp(-14.0 * dt))
	_ready_springs = true

func _auto(sk: Skeleton3D) -> PackedFloat32Array:      # ordre des groupes : Abs puis Pec, Biceps, Triceps, Delt, Quad, Ham, Calf (gauche, droite)
	var o := PackedFloat32Array(); o.resize(Tissue.MUSCLES.size()); var up := sk.get_bone_global_pose(_bones[&"UpperChest"]).basis
	o[0] = smoothstep(.17, .70, _bend(sk, &"Spine") + _bend(sk, &"Chest") + _bend(sk, &"UpperChest"))
	for s in 2:
		var n := "Left" if s == 0 else "Right"; var ua := sk.get_bone_global_pose(_bones[StringName(n + "UpperArm")]).basis.y; var la := sk.get_bone_global_pose(_bones[StringName(n + "LowerArm")]).basis.y
		var el := ua.angle_to(la); var th := sk.get_bone_global_pose(_bones[StringName(n + "UpperLeg")]).basis.y; var kn := th.angle_to(sk.get_bone_global_pose(_bones[StringName(n + "LowerLeg")]).basis.y); var hf := th.angle_to(-up.y)
		o[1 + s] = smoothstep(.25, .95, ua.dot(up.z)); o[3 + s] = smoothstep(.5, 1.9, el); o[5 + s] = smoothstep(.22, .05, el)
		o[7 + s] = smoothstep(-.35, .35, ua.dot(up.y)); o[9 + s] = maxf(.8 * smoothstep(.7, 1.8, kn), smoothstep(.7, 1.5, hf) * smoothstep(.6, .2, kn)); o[11 + s] = .6 * smoothstep(.9, 2.0, kn); o[13 + s] = smoothstep(.12, .55, -_bend(sk, StringName(n + "Foot")))
	return o

func _bend(sk: Skeleton3D, n: StringName) -> float:      # flexion autour de l'axe X de l'os, par rapport au repos
	var b := _bone(n); var q: Quaternion = (_rest[b] as Quaternion).inverse() * sk.get_bone_pose_rotation(b); return wrapf(2.0 * atan2(q.x, q.w), -PI, PI)

func _push(force: bool, sk: Skeleton3D = null, dt := 0.0) -> void:
	var a := PackedVector4Array(); var b := PackedVector4Array(); var c := PackedVector4Array(); var mu := PackedVector4Array(); mu.resize(16); var busy := false; var i := 0
	while i < _impacts.size():
		var e := _impacts[i]; e.t += dt; if e.t > .75: _impacts.remove_at(i)
		else: i += 1
	for e in _impacts:
		var t: float = e.t; var g := sk.get_bone_global_pose(e.b); var q: Vector3 = g * (e.q as Vector3); var d: Vector3 = (g.basis * (e.d as Vector3)).normalized()
		var k := sin(minf(t / .035, 1.0) * PI * .5) if t < .035 else exp(-(t - .035) / .13) * cos((t - .035) * 15.0)      # compression en 35 ms, puis retour amorti
		a.append(Vector4(q.x, q.y, q.z, e.r)); d *= k * float(e.depth) * dent_scale; b.append(Vector4(d.x, d.y, d.z, .007 * e.s * dent_scale * exp(-t / .13) * minf(t / .05, 1.0))); c.append(Vector4(t * 42.0, e.arm, e.leg, e.wrap)); busy = true
	if sk:
		var inv := sk.global_transform.basis.inverse()
		for j in Tissue.MUSCLES.size():
			var o := inv * (_x[j] - _p[j]); o *= jiggle_scale * .010 / (o.length() + .010)      # saturation douce sous 1 cm : muscles d'athlète, pas de gelée
			var w: float = _flex[j] * float(Tissue.MUSCLES[j][3])
			if o.length_squared() > 1e-8 or w > 1e-5: mu[j] = Vector4(o.x, o.y, o.z, w); busy = true
	if not (busy or _awake or force): return      # rien ne bouge : aucune écriture vers la carte graphique
	_awake = busy; a.resize(MAX_IMPACTS); b.resize(MAX_IMPACTS); c.resize(MAX_IMPACTS)
	for m in _mats:
		m.set_shader_parameter(&"muscle", mu); m.set_shader_parameter(&"impact_count", _impacts.size())
		if not _impacts.is_empty() or force: m.set_shader_parameter(&"impact_a", a); m.set_shader_parameter(&"impact_b", b); m.set_shader_parameter(&"impact_c", c)
