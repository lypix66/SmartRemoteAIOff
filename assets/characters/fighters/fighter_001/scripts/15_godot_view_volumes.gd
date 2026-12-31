extends SceneTree
## Étape D4 : images des volumes (vert = hurtboxes, rouge = hitboxes).  godot --path <projet_test> -s 15_godot_view_volumes.gd
const D := "res://assets/characters/fighters/fighter_001/fighter_001_volumes.tscn"
func _init() -> void:
	var exp: Dictionary = JSON.parse_string(FileAccess.get_file_as_string("res://expected.json")); await process_frame
	var env := WorldEnvironment.new(); env.environment = Environment.new(); env.environment.background_mode = Environment.BG_COLOR; env.environment.background_color = Color(.30, .32, .35)
	env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR; env.environment.ambient_light_color = Color(.8, .85, .95); env.environment.ambient_light_energy = .45; root.add_child(env)
	var l := DirectionalLight3D.new(); l.rotation_degrees = Vector3(-35, -35, 0); l.light_energy = .9; root.add_child(l)
	var cam := Camera3D.new(); cam.fov = 32; root.add_child(cam); cam.make_current()
	var f := []; var ms := {"Hurt": [], "Hit": []}
	for i in 2:
		var n: Node3D = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate(); root.add_child(n); var v: Node3D = (load(D) as PackedScene).instantiate(); n.find_children("*", "Skeleton3D", true, false)[0].add_child(v)
		var ap: AnimationPlayer = n.find_children("*", "AnimationPlayer", true, false)[0]; ap.play(ap.get_animation_list()[0]); ap.speed_scale = 0; f.append([n, ap])
		for k in ms: for a in v.find_children(k + "_*", "Area3D", true, false): for s in a.get_children():
			var m := MeshInstance3D.new(); var c := CapsuleMesh.new(); c.radius = s.shape.radius; c.height = s.shape.height; var t := StandardMaterial3D.new(); t.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA; t.cull_mode = BaseMaterial3D.CULL_BACK
			t.albedo_color = Color(.1, .9, .4, .38) if k == "Hurt" else Color(1, .12, .08, .55); c.material = t; m.mesh = c; m.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF; s.add_child(m); ms[k].append(m)
	f[1][0].position = Vector3(50, 0, 0)
	var shot := func(name: String, hurt: bool, hit: bool, from: Vector3, to: Vector3) -> void:
		for m in ms.Hurt: m.visible = hurt
		for m in ms.Hit: m.visible = hit
		cam.look_at_from_position(from, to); for i in 5: await process_frame
		root.get_texture().get_image().save_png("res://vol_%s.png" % name)
	for p in ["repos", "garde", "direct", "high_kick", "genou"]:
		f[0][1].seek(exp[p].time, true); for k in [["hurt", true, false], ["hit", false, true]]: await shot.call(p + "_" + k[0], k[1], k[2], Vector3(1.6, 1.2, 3.5), Vector3(0, .98, 0))
	f[0][1].seek(exp.crochet.time, true); f[1][1].seek(exp.garde.time, true); f[1][0].position = Vector3(.15, 0, .82); f[1][0].rotation.y = PI
	await shot.call("duel_corps", false, false, Vector3(3.3, 1.5, 1.2), Vector3(.1, 1.0, .4)); await shot.call("duel_volumes", true, true, Vector3(3.3, 1.5, 1.2), Vector3(.1, 1.0, .4)); quit()
