extends SceneTree
## Étape E5 : images des réactions, instant par instant. Temps réel du moteur, à 240 pas par seconde :
## godot --fixed-fps 240 --path <projet_test> -s 20_godot_view_reactions.gd -- <ventre|joue|low_kick|pectoral|muscles>
const D := "res://assets/characters/fighters/fighter_001/"
# zone, capsule visée, décalage du point de contact, direction, caméra (position relative au point), champ
const SHOTS := {
	"ventre": ["Abdomen", "garde", Vector3(0, .0, .13), Vector3(0, 0, -1), Vector3(1.05, .10, .62), 26.0],
	"joue": ["Head", "garde", Vector3(.075, -.05, .075), Vector3(-1, .05, -.55), Vector3(.35, .08, 1.0), 24.0],
	"low_kick": ["LeftThigh", "garde", Vector3(.09, -.07, .02), Vector3(-1, 0, 0), Vector3(.45, .0, 1.10), 26.0],
	"pectoral": ["Torso", "bras_leves", Vector3(.09, .0, .15), Vector3(0, 0, -1), Vector3(.75, .12, .85), 28.0]}
func _init() -> void:
	var exp: Dictionary = JSON.parse_string(FileAccess.get_file_as_string("res://expected.json")); await process_frame; var which: String = OS.get_cmdline_user_args()[0]
	var env := WorldEnvironment.new(); env.environment = Environment.new(); env.environment.background_mode = Environment.BG_COLOR; env.environment.background_color = Color(.22, .24, .27); env.environment.tonemap_mode = Environment.TONE_MAPPER_ACES
	env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR; env.environment.ambient_light_color = Color(.75, .82, .95); env.environment.ambient_light_energy = .22; root.add_child(env)
	for d in [[Vector3(-30, -62, 0), 1.05, Color(1, .95, .88)], [Vector3(-15, 140, 0), .8, Color(.8, .88, 1)]]:
		var l := DirectionalLight3D.new(); l.rotation_degrees = d[0]; l.light_energy = d[1]; l.light_color = d[2]; l.shadow_enabled = true; l.directional_shadow_max_distance = 6; root.add_child(l)
	var cam := Camera3D.new(); root.add_child(cam); cam.make_current(); cam.near = .02
	var n: Node3D = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate(); root.add_child(n); var sk: Skeleton3D = n.find_children("*", "Skeleton3D", true, false)[0]; var re: SkeletonModifier3D = load(D + "fighter_001_reaction.gd").new(); sk.add_child(re)
	var vol: Node3D = (load(D + "fighter_001_volumes.tscn") as PackedScene).instantiate(); sk.add_child(vol)
	var ap: AnimationPlayer = n.find_children("*", "AnimationPlayer", true, false)[0]; ap.play(ap.get_animation_list()[0]); ap.speed_scale = 0
	sk.modifier_callback_mode_process = Skeleton3D.MODIFIER_CALLBACK_MODE_PROCESS_IDLE
	var step := func(k: int) -> void: for i in k: await process_frame      # rien à dessiner entre deux images : la boucle de rendu est coupée (exige --fixed-fps)
	var snap := func(name: String) -> void:
		RenderingServer.render_loop_enabled = true; await RenderingServer.frame_post_draw; RenderingServer.render_loop_enabled = false
		root.get_texture().get_image().save_png("res://rea_%s.png" % name)
	RenderingServer.render_loop_enabled = false
	if which == "muscles":
		ap.seek(exp.crochet.time, true); cam.fov = 30
		for on in [false, true]:
			re.auto_flex = on; re.brace(1.0 if on else 0.0); await step.call(240); var c: Vector3 = vol.hurtbox("LeftUpperArm").get_child(0).global_position; cam.look_at_from_position(c + Vector3(-.15, .45, 1.05), c + Vector3(-.05, -.02, .05)); await snap.call("muscles_%d" % int(on))
		quit(); return
	var s: Array = SHOTS[which]; ap.seek(exp[s[1]].time, true); await step.call(200); var h: Area3D = vol.hurtbox(s[0]); var c: Vector3 = (h.get_child(0) as Node3D).global_position; var pt: Vector3 = c + s[2]; cam.fov = s[5]; cam.look_at_from_position(pt + s[4], pt - Vector3(0, 0, .06)); await snap.call(which + "_0")
	re.impact(h, pt, s[3], 1.0); var t := 0
	for k in [9, 24, 60, 170]: await step.call(k - t); t = k; await snap.call("%s_%d" % [which, k])      # 37, 100, 250 et 710 ms
	quit()
