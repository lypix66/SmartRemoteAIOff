extends SceneTree
## Étape E6 : vraies attaques entre deux combattants, détectées par les volumes de l'étape D. Vitesse réelle puis ralenti x5.
## godot --fixed-fps 120 --path <projet_test> -s 21_godot_video.gd -- <direct|crochet|genou|high_kick> <dossier_images>
## Mouvements de test obtenus en mélangeant deux poses : ce ne sont PAS des animations de jeu.
const D := "res://assets/characters/fighters/fighter_001/"
# hitbox, distance de l'adversaire, durée de la montée (s), caméra, instant d'allumage (part de la montée)
const ATK := {"direct": [&"RightFist", .92, .10, Vector3(2.5, 1.45, .55), .8], "crochet": [&"LeftFist", .80, .12, Vector3(-2.3, 1.55, .9), .8], "genou": [&"RightKnee", .62, .16, Vector3(2.4, 1.25, .75), .7], "high_kick": [&"LeftFoot", .80, .18, Vector3(-1.5, 1.5, 2.5), .8]}
var exp: Dictionary
class F:
	var node: Node3D; var sk: Skeleton3D; var re: SkeletonModifier3D; var vol: Node3D; var ap: AnimationPlayer; var poses := {}
	func sample(n: String, t: float) -> void:
		ap.seek(t, true); var q := []; for i in sk.get_bone_count(): q.append(sk.get_bone_pose_rotation(i))
		poses[n] = [q, sk.get_bone_pose_position(sk.find_bone("Hips"))]
	func mix(a: String, b: String, w: float) -> void:
		for i in sk.get_bone_count(): sk.set_bone_pose_rotation(i, (poses[a][0][i] as Quaternion).slerp(poses[b][0][i], w))
		sk.set_bone_pose_position(sk.find_bone("Hips"), (poses[a][1] as Vector3).lerp(poses[b][1], w))
func spawn() -> F:
	var f := F.new(); f.node = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate(); root.add_child(f.node); f.sk = f.node.find_children("*", "Skeleton3D", true, false)[0]
	f.re = load(D + "fighter_001_reaction.gd").new(); f.sk.add_child(f.re)
	var ct := CopyTransformModifier3D.new(); f.sk.add_child(ct); ct.setting_count = 4; var k := 0
	for s in ["Left", "Right"]: for t in [["UpperArmTwist", "UpperArm", .65, true], ["LowerArmTwist", "Hand", .50, false]]:
		ct.set_apply_bone_name(k, s + t[0]); ct.set_reference_bone_name(k, s + t[1]); ct.set_amount(k, t[2]); ct.set_copy_position(k, false); ct.set_copy_rotation(k, true); ct.set_copy_scale(k, false)
		ct.set_axis_x_enabled(k, false); ct.set_axis_y_enabled(k, true); ct.set_axis_z_enabled(k, false); ct.set_axis_y_inverted(k, t[3]); ct.set_relative(k, true); ct.set_additive(k, false); k += 1
	f.vol = (load(D + "fighter_001_volumes.tscn") as PackedScene).instantiate(); f.sk.add_child(f.vol); f.ap = f.node.find_children("*", "AnimationPlayer", true, false)[0]; f.ap.play(f.ap.get_animation_list()[0]); f.ap.speed_scale = 0
	for p in ["garde", "direct", "crochet", "genou", "high_kick"]: f.sample(p, exp[p].time)
	f.ap.active = false; f.mix("garde", "garde", 0); f.sk.modifier_callback_mode_process = Skeleton3D.MODIFIER_CALLBACK_MODE_PROCESS_PHYSICS; return f
func _init() -> void:
	exp = JSON.parse_string(FileAccess.get_file_as_string("res://expected.json")); await process_frame; var arg := OS.get_cmdline_user_args(); var atk: Array = ATK[arg[0]]; Engine.physics_ticks_per_second = 120
	var env := WorldEnvironment.new(); env.environment = Environment.new(); env.environment.background_mode = Environment.BG_COLOR; env.environment.background_color = Color(.20, .22, .26); env.environment.tonemap_mode = Environment.TONE_MAPPER_ACES
	env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR; env.environment.ambient_light_color = Color(.75, .82, .95); env.environment.ambient_light_energy = .3; root.add_child(env)
	for d in [[Vector3(-38, 60, 0), 1.0, Color(1, .95, .88)], [Vector3(-20, -110, 0), .7, Color(.8, .88, 1)]]:
		var l := DirectionalLight3D.new(); l.rotation_degrees = d[0]; l.light_energy = d[1]; l.light_color = d[2]; l.shadow_enabled = true; l.directional_shadow_max_distance = 8; root.add_child(l)
	var cam := Camera3D.new(); cam.fov = 40 if arg[0] == "high_kick" else 31; root.add_child(cam); cam.make_current(); cam.look_at_from_position(atk[3], Vector3(0, 1.12, .42)); RenderingServer.render_loop_enabled = false      # exige --fixed-fps
	var a := spawn(); var b := spawn(); a.mix(arg[0], arg[0], 0); for i in 4: await physics_frame
	var aim: float = a.vol.hitbox(atk[0]).get_child(0).global_position.x; b.node.position = Vector3(aim, 0, atk[1]); b.node.rotation.y = atan2(-aim, -atk[1]) if absf(aim) > .3 else PI; cam.look_at_from_position(atk[3] + Vector3(aim * .5, 0, 0), Vector3(aim * (.5 if arg[0] == "high_kick" else .62), 1.24, .5)); a.mix("garde", "garde", 0); var img := 0; var log := ""
	for slow in [1, 5]:      # 1 pas = 1/120 s ; image tous les 4 pas (30 i/s réel) puis à chaque pas ou presque (ralenti)
		for i in 60: await physics_frame
		var done := false; var wait := 0; var vel := Vector3.ZERO; var prev: Vector3 = a.vol.hitbox(atk[0]).get_child(0).global_position; var every: float = 4.0 / slow; var next := 0.0; var up: float = atk[2]
		for i in 130:
			var t := (i - 14) / 120.0; if not done and is_equal_approx(t, ceilf(atk[2] * float(atk[4]) * 120.0) / 120.0): a.vol.arm(atk[0])      # la hitbox ne s'allume qu'en fin de geste
			var w := smoothstep(0, 1, t / up) if t < up else 1.0 - smoothstep(0, 1, (t - up - .10) / .28)
			if done and t < up: w = minf(w, .93)
			a.mix("garde", arg[0], w); await physics_frame; await process_frame; var h: Area3D = a.vol.hitbox(atk[0]); var now: Vector3 = h.get_child(0).global_position
			if not done and t > 0:
				var c: Array = a.vol.contacts(atk[0]); var pri := ["Head", "Abdomen", "Torso", "Neck", "Pelvis"]; c.sort_custom(func(p, q): return pri.find(String(p.get_meta(&"zone"))) % 99 < pri.find(String(q.get_meta(&"zone"))) % 99); c = c.filter(func(p): return String(p.get_meta(&"zone")) in pri)
				if (now - prev).length() > vel.length() and wait <= 1: vel = now - prev      # direction mémorisée avant l'arrêt du membre : après, elle est nulle
				if c: wait += 1
				if wait > 2: b.re.impact(c[0], b.re.contact_point(h, c[0]), vel, 1.0); done = true; a.vol.disarm(atk[0]); log = "%s, %.0f ms apres le depart, a %.1f m/s" % [c[0].name, t * 1000, vel.length() * 120]
			prev = now
			while i >= next:
				RenderingServer.render_loop_enabled = true; await RenderingServer.frame_post_draw; RenderingServer.render_loop_enabled = false; root.get_texture().get_image().save_jpg("%s/%s_%04d.jpg" % [arg[1], arg[0], img], .93); img += 1; next += every
				if every < 1.0: next = maxf(next, i + 1)
		a.vol.disarm(atk[0])
	print("VIDEO ", arg[0], " : ", img, " images, touche ", log if log else "RIEN"); quit()
