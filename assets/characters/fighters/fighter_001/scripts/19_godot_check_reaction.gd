extends SceneTree
## Étape E4 : contrôle des réactions (recul, retour au calme, muscles, coût, chaîne complète avec les volumes de l'étape D).
## godot --headless --path <projet_test> -s 19_godot_check_reaction.gd
const D := "res://assets/characters/fighters/fighter_001/"
var exp: Dictionary; var fails := 0
class F:
	var node: Node3D; var sk: Skeleton3D; var re: SkeletonModifier3D; var vol: Node3D; var ap: AnimationPlayer; var out := {}
	func grab() -> void: for b in ["Head", "Neck", "UpperChest", "Hips"]: out[b] = sk.get_bone_global_pose(sk.find_bone(b))
	func ang(b: String, r: Dictionary) -> float: return rad_to_deg((out[b].basis.get_rotation_quaternion() as Quaternion).angle_to(r[b].basis.get_rotation_quaternion()))
func ok(c: bool, t: String) -> void:
	print("REAC ", "OK    " if c else "ECHEC ", t); if not c: fails += 1
func spawn(manual := true) -> F:
	var f := F.new(); f.node = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate(); root.add_child(f.node); f.sk = f.node.find_children("*", "Skeleton3D", true, false)[0]
	f.re = load(D + "fighter_001_reaction.gd").new(); f.sk.add_child(f.re); f.vol = (load(D + "fighter_001_volumes.tscn") as PackedScene).instantiate(); f.sk.add_child(f.vol)
	f.ap = f.node.find_children("*", "AnimationPlayer", true, false)[0]; f.ap.play(f.ap.get_animation_list()[0]); f.ap.speed_scale = 0; f.ap.callback_mode_process = AnimationMixer.ANIMATION_CALLBACK_MODE_PROCESS_MANUAL if manual else AnimationMixer.ANIMATION_CALLBACK_MODE_PROCESS_PHYSICS
	f.sk.modifier_callback_mode_process = Skeleton3D.MODIFIER_CALLBACK_MODE_PROCESS_MANUAL if manual else Skeleton3D.MODIFIER_CALLBACK_MODE_PROCESS_PHYSICS; f.sk.skeleton_updated.connect(f.grab); return f
func pose(f: F, t: float) -> void: f.ap.seek(t, true)
func step(f: F, n: int, dt := 1.0 / 60) -> void:      # advance() ne fait qu'accumuler le temps : la notification applique tout de suite
	for i in n: f.sk.advance(dt); f.sk.notification(Skeleton3D.NOTIFICATION_UPDATE_SKELETON)
func calm(f: F, p: String) -> Dictionary: f.re.reset(); pose(f, exp[p].time); step(f, 90); return f.out.duplicate()
func finite(f: F) -> bool: return f.re._head.is_finite() and f.re._trunk.is_finite() and Array(f.re._x).all(func(v): return v.is_finite())

func _init() -> void:
	exp = JSON.parse_string(FileAccess.get_file_as_string("res://expected.json")); await process_frame
	var f := spawn(); await process_frame; await process_frame
	var r := calm(f, "repos"); var rs := []
	for i in 15: if f.re._flex[i] > 0.0005: rs.append("%s %.4f" % [load(D + "fighter_001_tissue.gd").MUSCLES[i][0], f.re._flex[i]])
	if rs: print("REAC   detail contraction residuelle : ", rs)
	ok(f.ang("Head", r) < .06 and not f.re._awake, "au repos : aucun mouvement, aucune ecriture vers la carte graphique")
	# 1. chaque coup : recul maximal, instant du maximum, retour au calme
	r = calm(f, "garde"); var tab := {"Head": [Vector3(0, .10, .6), 1.0], "Torso": [Vector3(0, 0, 1), 1.0], "Abdomen": [Vector3(0, 0, 1), 1.0], "Pelvis": [Vector3(1, 0, .2), 1.0], "LeftThigh": [Vector3(1, 0, 0), 1.0], "LeftShin": [Vector3(0, 0, 1), 1.0]}
	for z in tab:
		r = calm(f, "garde"); var h: Area3D = f.vol.hurtbox(z); var from: Vector3 = (tab[z][0] as Vector3).normalized(); var c := (h.get_child(0) as Node3D).global_position; var head0: Vector3 = f.vol.hurtbox("Head").get_child(0).global_position
		f.re.impact(h, c + from * .10, -from, 1.0); var pk := 0.0; var pt := 0.0; var tk := 0.0; var end := 0.0; var mv := 0.0
		for i in 180:
			step(f, 1); var a := f.ang("Head", r); var b := f.ang("UpperChest", r); tk = maxf(tk, b); if a > pk: pk = a; pt = (i + 1) / 60.0
			if a > .5 or b > .5: end = (i + 1) / 60.0
			mv = maxf(mv, (f.vol.hurtbox("Head").get_child(0) as Node3D).global_position.distance_to(head0))
		var e := maxf(f.ang("Head", r), f.ang("UpperChest", r)); print("REAC INFO  coup max %-10s tete %4.1f deg a %3.0f ms | buste %4.1f deg | hurtbox tete deplacee de %3.0f mm | calme apres %.2f s | ecart final %.3f deg" % [z, pk, pt * 1000, tk, mv * 1000, end, e])
		if e > .05 or not finite(f): fails += 1
	# 2. uppercut et crochet : la tête part dans le bon sens
	r = calm(f, "garde"); f.re.impact(f.vol.hurtbox("Head"), f.vol.hurtbox("Head").get_child(1).global_position + Vector3(0, -.06, .06), Vector3(0, 1, -.35), 1.0); step(f, 6); var up: float = (f.out.Head.basis.z.y - r.Head.basis.z.y); ok(up > .15, "uppercut : le visage part vers le haut (%.2f)" % up)
	r = calm(f, "garde"); f.re.impact(f.vol.hurtbox("Head"), f.vol.hurtbox("Head").get_child(1).global_position + Vector3(.07, 0, .05), Vector3(-1, 0, -.1), 1.0); step(f, 6); var lat: float = f.out.Head.basis.z.x - r.Head.basis.z.x; ok(lat < -.15, "crochet venant de sa gauche : le visage tourne vers sa droite (%.2f)" % lat)
	r = calm(f, "garde"); f.re.impact(f.vol.hurtbox("Abdomen"), f.vol.hurtbox("Abdomen").get_child(0).global_position + Vector3(0, 0, .12), Vector3(0, 0, -1), 1.0); step(f, 7); var fold: float = f.out.UpperChest.basis.y.z - r.UpperChest.basis.y.z; ok(fold > .05, "coup au ventre : le buste se plie vers l'avant (%.2f)" % fold)
	# 3. même réaction à 30, 60 et 120 images par seconde
	var pk := []
	for fps in [30, 60, 120]:
		r = calm(f, "garde"); f.re.impact(f.vol.hurtbox("Head"), f.vol.hurtbox("Head").get_child(1).global_position + Vector3(0, .02, .10), Vector3(0, 0, -1), 1.0); var m := 0.0
		for i in fps: step(f, 1, 1.0 / fps); m = maxf(m, f.ang("Head", r))
		pk.append(m)
	ok(absf(pk[0] - pk[2]) / pk[2] < .12, "recul identique a 30 / 60 / 120 i/s : %.1f / %.1f / %.1f deg" % pk)
	# 4. rafale et téléportation
	r = calm(f, "garde"); seed(3); var mh := 0.0; var zs := ["Head", "Torso", "Abdomen", "LeftThigh", "RightForearm", "Neck"]
	for i in 60: var h: Area3D = f.vol.hurtbox(zs[randi() % 6]); f.re.impact(h, h.get_child(0).global_position + Vector3(0, 0, .08), Vector3(randf_range(-1, 1), randf_range(-.4, .6), -1), 1.0); step(f, 1); mh = maxf(mh, f.ang("Head", r))
	ok(finite(f) and mh < 90 and f.re._impacts.size() <= 4, "rafale de 60 coups en 1 s : stable, tete limitee a %.0f deg" % mh); step(f, 240); ok(f.ang("Head", r) < .05, "retour au calme apres la rafale")
	f.node.position = Vector3(5, 0, 2); step(f, 1); var j := 0.0
	for i in 15: j = maxf(j, f.re._x[i].distance_to(f.re._p[i]))
	ok(j < .0005, "teleportation : aucun tremblement parasite"); f.node.position = Vector3.ZERO
	# 5. muscles : contraction selon la pose, inertie sur un direct lancé en 120 ms
	var T: GDScript = load(D + "fighter_001_tissue.gd")
	for p in ["repos", "garde", "direct", "crochet", "high_kick", "accroupi", "corps_plie"]:
		calm(f, p); var l := []
		for i in 15: if f.re._flex[i] > .15: l.append("%s %.0f%%" % [T.MUSCLES[i][0], f.re._flex[i] * 100])
		print("REAC INFO  muscles contractes, ", p, " : ", ", ".join(l) if l else "aucun"); if p == "repos" and l: fails += 1
	calm(f, "garde"); var mx := PackedFloat32Array(); mx.resize(15)
	for i in 40: pose(f, lerpf(exp.garde.time, exp.direct.time, minf(i / 7.0, 1.0))); step(f, 1); for k in 15: var o: float = f.re._x[k].distance_to(f.re._p[k]); mx[k] = maxf(mx[k], o * 10.0 / (o + .010))
	var s := []; for k in 15: s.append("%s %.0f" % [T.MUSCLES[k][0], mx[k]])
	print("REAC INFO  inertie pendant un direct (mm) : ", ", ".join(s)); ok(mx[4] > 1 and Array(mx).max() < 8.0, "inertie presente et bornee : %.1f mm au plus" % Array(mx).max())
	# 6. coût processeur
	for c in ["repos", "garde", "4 impacts"]:
		calm(f, "repos" if c == "repos" else "garde"); var t := 0
		for i in 300:
			if c == "4 impacts" and i % 20 == 0: for z in ["Head", "Torso", "Abdomen", "LeftThigh"]: f.re.impact(f.vol.hurtbox(z), f.vol.hurtbox(z).get_child(0).global_position + Vector3(0, 0, .1), Vector3(0, 0, -1), .5)
			var t0 := Time.get_ticks_usec(); f.re._process_modification_with_delta(1.0 / 60); t += Time.get_ticks_usec() - t0
		print("REAC INFO  cout du script, ", c, " : %.0f microsecondes par image et par combattant (serveur, pas le S24)" % (t / 300.0))
	f.node.queue_free(); await process_frame
	# 7. chaîne complète : un direct touche l'adversaire, qui réagit
	var a := spawn(false); var b := spawn(false); b.node.position = Vector3(-.12, 0, .95); b.node.rotation.y = PI; pose(a, exp.garde.time); pose(b, exp.garde.time)
	for i in 20: await physics_frame
	var r0 := b.out.duplicate(); var a0 := a.out.duplicate(); var hit := ""; var peak := 0.0; a.vol.arm(&"RightFist"); var prev: Vector3 = a.vol.hitbox(&"RightFist").get_child(0).global_position
	for i in 60:
		pose(a, lerpf(exp.garde.time, exp.direct.time, clampf(i / 8.0, 0, 1))); await physics_frame; var fist: Area3D = a.vol.hitbox(&"RightFist"); var now: Vector3 = fist.get_child(0).global_position
		if hit == "":
			var c: Array = a.vol.contacts(&"RightFist")
			if c: hit = "%s apres %d ms" % [String(c[0].name), i * 1000 / 60]; b.re.impact(c[0], b.re.contact_point(fist, c[0]), now - prev, .9); a.vol.disarm(&"RightFist")
		prev = now; peak = maxf(peak, maxf(b.ang("Head", r0), b.ang("UpperChest", r0)))
	ok(hit != "" and peak > 3, "chaine complete : %s, adversaire secoue de %.1f deg" % [hit, peak]); ok(a.re._impacts.is_empty(), "l'attaquant, lui, n'encaisse rien")
	print("REAC bilan : ", "TOUT EST OK" if fails == 0 else "%d ECHEC(S)" % fails); quit(fails)
