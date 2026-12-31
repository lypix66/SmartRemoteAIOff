extends SceneTree
## Étape C4 : contrôle du rig dans Godot 4.8. Compare chaque sommet déformé par Godot à la position attendue par Blender.
## godot --path <projet_test> --rendering-method mobile -s 11_godot_check_rig.gd
const TWIST := [["UpperArmTwist", "UpperArm", .65, true], ["LowerArmTwist", "Hand", .50, false]]  # os, source, part, inversé
var skel: Skeleton3D
var meshes: Array[MeshInstance3D] = []
var heads := {}
var baked := {}

func _init() -> void:
	var n: Node3D = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate()
	root.add_child(n); await process_frame
	skel = n.find_children("*", "Skeleton3D", true, false)[0]
	for m in n.find_children("*", "MeshInstance3D", true, false): meshes.append(m)
	var prof := SkeletonProfileHumanoid.new(); var known := {}; var missing := []
	for i in prof.bone_size: known[String(prof.get_bone_name(i))] = true
	var extra := []
	for i in skel.get_bone_count():
		if not known.has(skel.get_bone_name(i)): extra.append(skel.get_bone_name(i))
	for k in known: if skel.find_bone(k) < 0: missing.append(k)
	print("RIG os=", skel.get_bone_count(), " hors profil=", extra, " absents du profil=", missing)
	for m in meshes:
		var a := m.mesh.surface_get_arrays(0)
		print("RIG ", m.name, " sommets=", a[Mesh.ARRAY_VERTEX].size(), " influences=", a[Mesh.ARRAY_WEIGHTS].size() / a[Mesh.ARRAY_VERTEX].size(), " lods=", RenderingServer.mesh_get_surface(m.mesh.get_rid(), 0).get("lods", []).size())
	var ap: AnimationPlayer = n.find_children("*", "AnimationPlayer", true, false)[0]; var anim := ap.get_animation_list()[0]
	var ct := CopyTransformModifier3D.new(); ct.name = "TwistDriver"; skel.add_child(ct); ct.setting_count = 4; var k := 0
	for s in ["Left", "Right"]:
		for t in TWIST:
			ct.set_apply_bone_name(k, s + t[0]); ct.set_reference_bone_name(k, s + t[1]); ct.set_amount(k, t[2])
			ct.set_copy_position(k, false); ct.set_copy_rotation(k, true); ct.set_copy_scale(k, false)
			ct.set_axis_x_enabled(k, false); ct.set_axis_y_enabled(k, true); ct.set_axis_z_enabled(k, false); ct.set_axis_y_inverted(k, t[3])
			ct.set_relative(k, true); ct.set_additive(k, false); k += 1
	skel.skeleton_updated.connect(_grab)
	_scene_setup(); var cam: Camera3D = root.get_camera_3d()
	var exp: Dictionary = JSON.parse_string(FileAccess.get_file_as_string("res://expected.json"))
	var map := {}
	for m in meshes: map[m.name] = _match(m, _read("repos", m.name))
	ap.play(anim); ap.speed_scale = 0
	for on in [true, false]:
		ct.active = on; var worst := 0.0; var worst_b := 0.0
		for p in exp:
			ap.seek(exp[p].time, true); skel.force_update_all_bone_transforms()
			for i in 3: await process_frame
			if not on: _grab()   # sans modificateur actif, le signal n'est pas émis
			var e := 0.0; var se := 0.0; var c := 0
			for m in meshes:
				var ref := _read(p, m.name); var got: PackedVector3Array = baked[m.name]
				for i in got.size():
					var d := got[i].distance_to(ref[map[m.name][i]]); e = maxf(e, d); se += d; c += 1
			var eb := 0.0
			for b in exp[p].bones: var v: Array = exp[p].bones[b]; eb = maxf(eb, (heads[b] as Vector3).distance_to(Vector3(v[0], v[1], v[2])))
			worst = maxf(worst, e); worst_b = maxf(worst_b, eb)
			if on: print("RIG pose ", p, " : ecart sommets max %.2f mm moyen %.3f mm | os max %.2f mm" % [e * 1000, se / c * 1000, eb * 1000])
			if on and DisplayServer.get_name() != "headless" and p != "repos":
				cam.look_at_from_position(Vector3(1.75, 1.15, 3.5), Vector3(0, .98, 0)); for i in 3: await process_frame
				root.get_texture().get_image().save_png("res://pose_%s.png" % p)
		print("RIG pilotage torsion ", "ACTIF" if on else "COUPE", " : ecart max sommets %.2f mm, os %.2f mm" % [worst * 1000, worst_b * 1000])
	quit()

func _grab() -> void:   # les modificateurs ne sont visibles qu'ici : Godot restaure la pose animée ensuite
	for i in skel.get_bone_count(): heads[skel.get_bone_name(i)] = (skel.global_transform * skel.get_bone_global_pose(i)).origin
	for m in meshes: baked[m.name] = m.bake_mesh_from_current_skeleton_pose().surface_get_arrays(0)[Mesh.ARRAY_VERTEX]

func _read(p: String, m: String) -> PackedVector3Array:
	var f := FileAccess.get_file_as_bytes("res://exp_%s_%s.bin" % [p, m]).to_float32_array(); var o := PackedVector3Array(); o.resize(f.size() / 3)
	for i in o.size(): o[i] = Vector3(f[3 * i], f[3 * i + 1], f[3 * i + 2])
	return o

func _match(m: MeshInstance3D, ref: PackedVector3Array) -> PackedInt32Array:   # sommet Godot -> sommet Blender, via la pose de repos
	var g := {}; const S := .002
	for i in ref.size():
		var k := Vector3i((ref[i] / S).floor()); if not g.has(k): g[k] = []
		g[k].append(i)
	var v: PackedVector3Array = m.mesh.surface_get_arrays(0)[Mesh.ARRAY_VERTEX]; var out := PackedInt32Array(); var worst := 0.0
	for p in v:
		var c := Vector3i((p / S).floor()); var best := 9.0; var bi := -1
		for x in 3: for y in 3: for z in 3:
			for i in g.get(c + Vector3i(x - 1, y - 1, z - 1), []):
				var d := p.distance_to(ref[i]); if d < best: best = d; bi = i
		out.append(bi); worst = maxf(worst, best)
	print("RIG correspondance ", m.name, " : ecart max %.4f mm" % (worst * 1000)); return out

func _scene_setup() -> void:
	var env := WorldEnvironment.new(); env.environment = Environment.new(); env.environment.background_mode = Environment.BG_COLOR
	env.environment.background_color = Color(.30, .32, .35); env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.environment.ambient_light_color = Color(.75, .82, .95); env.environment.ambient_light_energy = .30; env.environment.tonemap_mode = Environment.TONE_MAPPER_ACES; root.add_child(env)
	for d in [[Vector3(-35, -35, 0), .95, Color(1, .95, .88)], [Vector3(-20, 150, 0), .75, Color(.8, .88, 1)]]:
		var l := DirectionalLight3D.new(); l.rotation_degrees = d[0]; l.light_energy = d[1]; l.light_color = d[2]; l.shadow_enabled = true; root.add_child(l)
	var cam := Camera3D.new(); cam.fov = 32; root.add_child(cam); cam.look_at_from_position(Vector3(1.75, 1.15, 3.5), Vector3(0, .98, 0)); cam.make_current()
