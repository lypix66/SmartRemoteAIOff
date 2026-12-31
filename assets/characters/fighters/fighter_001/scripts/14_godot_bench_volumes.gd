extends SceneTree
## Étape D3 : coût des volumes, 4 combattants animés. Un mode par lancement, sans limite de vitesse :
## godot --headless --fixed-fps 60 --path <projet_test> -s 14_godot_bench_volumes.gd -- <sans|repos|une_active|toutes_actives>
## (Performance.TIME_PHYSICS_PROCESS donne le PIC par seconde, pas la moyenne : ne pas s'y fier.)
func _init() -> void:
	var mode: String = OS.get_cmdline_user_args()[0]; await process_frame
	for i in 4:
		var n: Node3D = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate(); n.position = Vector3(i % 2, 0, i / 2); root.add_child(n)
		var ap: AnimationPlayer = n.find_children("*", "AnimationPlayer", true, false)[0]; var an := ap.get_animation_list()[0]
		ap.callback_mode_process = AnimationMixer.ANIMATION_CALLBACK_MODE_PROCESS_PHYSICS; ap.get_animation(an).loop_mode = Animation.LOOP_LINEAR; ap.play(an)
		if mode == "sans": continue
		var v: Node3D = (load("res://assets/characters/fighters/fighter_001/fighter_001_volumes.tscn") as PackedScene).instantiate(); n.find_children("*", "Skeleton3D", true, false)[0].add_child(v)
		for a in v.find_children("Hit_*", "Area3D", true, false): if mode == "toutes_actives" or (mode == "une_active" and a.name == "Hit_LeftFist"): v.arm(String(a.name).trim_prefix("Hit_"))
	for i in 60: await physics_frame
	var best := 1e9; var tot := 0.0
	for r in 5:
		var t := Time.get_ticks_usec()
		for i in 120: await physics_frame
		var d := (Time.get_ticks_usec() - t) / 120000.0; best = minf(best, d); tot += d / 5
	print("BENCH %-15s moyenne %.3f ms/tick, meilleur %.3f" % [mode, tot, best]); quit()
