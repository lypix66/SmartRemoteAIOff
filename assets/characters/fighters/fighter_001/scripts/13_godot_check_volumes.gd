extends SceneTree
## Étape D2 : contrôle des volumes dans Godot 4.8. À lancer dans le projet de test de 10_export_rig_test.py,
## après y avoir copié fighter_001_volumes.tscn et .gd dans assets/characters/fighters/fighter_001/ :  godot --path <projet_test> -s 13_godot_check_volumes.gd
var exp: Dictionary
var fails := 0

class Fighter:
	var node: Node3D; var skel: Skeleton3D; var vol: Node3D; var ap: AnimationPlayer; var hurt := {}; var hit := {}
	func at(s: Area3D) -> Vector3: return (s.get_node("Shape1") as Node3D).global_position

func arm(h: Area3D, on: bool) -> void:   # passe par le script livré, comme le fera le jeu
	var v: Node = h.get_parent().get_parent(); var n := String(h.name).trim_prefix("Hit_")
	if on: v.arm(n)
	else: v.disarm(n)
func ok(c: bool, t: String) -> void:
	print("VOLT ", "OK    " if c else "ECHEC ", t); if not c: fails += 1

func spawn() -> Fighter:
	var f := Fighter.new(); f.node = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate(); root.add_child(f.node)
	f.skel = f.node.find_children("*", "Skeleton3D", true, false)[0]; f.ap = f.node.find_children("*", "AnimationPlayer", true, false)[0]
	f.vol = (load("res://assets/characters/fighters/fighter_001/fighter_001_volumes.tscn") as PackedScene).instantiate(); f.skel.add_child(f.vol)     # seul geste nécessaire : enfant du Skeleton3D
	f.ap.callback_mode_process = AnimationMixer.ANIMATION_CALLBACK_MODE_PROCESS_PHYSICS
	for a in f.vol.find_children("*", "Area3D", true, false): (f.hurt if a.is_in_group("hurtbox") else f.hit)[String(a.name)] = a
	f.ap.play(f.ap.get_animation_list()[0]); f.ap.speed_scale = 0; return f

func pose(f: Fighter, p: String) -> void: f.ap.seek(exp[p].time, true)
func ticks(n: int) -> void: for i in n: await physics_frame
func V(a: Array) -> Vector3: return Vector3(a[0], a[1], a[2])

func _init() -> void:
	exp = JSON.parse_string(FileAccess.get_file_as_string("res://expected.json")); await process_frame
	print("VOLT moteur physique : ", ProjectSettings.get_setting("physics/3d/physics_engine"))
	var a := spawn(); var b := spawn(); b.node.position = Vector3(30, 0, 0); await ticks(3)
	ok(a.hurt.size() == 21 and a.hit.size() == 10, "21 hurtboxes et 10 hitboxes trouvees par groupe")
	# 1. alignement, y compris ce que voit réellement le serveur physique
	var worst := 0.0; var wang := 0.0; var wphy := 0.0
	for p in exp:
		pose(a, p); await ticks(3)
		for n in exp[p].volumes:
			var ar: Area3D = a.hurt.get(n, a.hit.get(n)); var k := 1
			for e in exp[p].volumes[n]:
				var s: CollisionShape3D = ar.get_node("Shape%d" % k); worst = maxf(worst, s.global_position.distance_to(V(e[0]))); wang = maxf(wang, rad_to_deg(acos(clampf(absf(s.global_basis.y.normalized().dot(V(e[1]).normalized())), 0, 1))))
				var ph: Transform3D = PhysicsServer3D.body_get_state(ar.get_rid(), PhysicsServer3D.BODY_STATE_TRANSFORM) if false else PhysicsServer3D.area_get_transform(ar.get_rid()); wphy = maxf(wphy, (ph * s.transform).origin.distance_to(V(e[0]))); k += 1
	ok(worst < .0005 and wang < .1, "suivi des os sur %d poses : ecart max %.3f mm, %.3f deg" % [exp.size(), worst * 1000, wang])
	ok(wphy < .0005, "position vue par le moteur physique : ecart max %.3f mm" % (wphy * 1000))
	# 2. chaque hitbox, activée seule, détecte ; éteinte, elle ne détecte plus ; les autres restent muettes
	pose(a, "repos"); pose(b, "repos"); await ticks(3); var good := 0
	for n in a.hit:
		var h: Area3D = a.hit[n]; b.node.position += a.at(h) - b.at(b.hurt["Hurt_Head"]); await ticks(4)
		var before: int = a.vol.contacts(n.trim_prefix("Hit_")).size(); arm(h, true); await ticks(4)
		var on: bool = h.get_overlapping_areas().has(b.hurt["Hurt_Head"]); var quiet := true
		for m in a.hit: if m != n and a.vol.contacts(m.trim_prefix("Hit_")).size() > 0: quiet = false
		arm(h, false); await ticks(3); var off: bool = not h.monitoring and a.vol.contacts(n.trim_prefix("Hit_")).is_empty()
		if before == 0 and on and quiet and off: good += 1
		else: print("VOLT   detail ", n, " avant=", before, " on=", on, " autres muettes=", quiet, " eteinte=", off)
	ok(good == 10, "hitboxes activables une par une : %d/10" % good); good = 0
	# 3. chaque hurtbox est touchable, et désactivable sans affecter ses voisines
	var fist: Area3D = a.hit["Hit_RightFist"]; arm(fist, true)
	for n in b.hurt:
		var u: Area3D = b.hurt[n]; b.node.position += a.at(fist) - b.at(u); await ticks(4); var on := fist.get_overlapping_areas().has(u)
		b.vol.set_vulnerable(n.trim_prefix("Hurt_"), false); await ticks(3); var off := not fist.get_overlapping_areas().has(u); b.vol.set_vulnerable(n.trim_prefix("Hurt_"), true); await ticks(1)
		var others := true
		for m in b.hurt: if m != n and not b.hurt[m].monitorable: others = false
		if on and off and others: good += 1
		else: print("VOLT   detail ", n, " touche=", on, " eteinte=", off)
	ok(good == 21, "hurtboxes touchables et desactivables une par une : %d/21" % good)
	b.node.position = Vector3(30, 0, 0); await ticks(4)
	var own := fist.get_overlapping_areas().filter(func(q): return a.hurt.values().has(q)).map(func(q): return String(q.name))
	print("VOLT INFO  contacts bruts avec son propre corps : ", own); ok(a.vol.contacts("RightFist").is_empty(), "contacts() ignore les volumes du combattant lui-meme")
	arm(fist, false); a.vol.arm("LeftFoot"); a.vol.arm("RightElbow"); await ticks(2); a.vol.disarm_all(); await ticks(2)
	ok(a.hit.values().all(func(q): return not q.monitoring and q.get_node("Shape1").disabled), "disarm_all() eteint les 10 hitboxes")
	# 4. situations réelles : adversaire face à face, retourné de 180 degrés
	b.node.rotation.y = PI; pose(b, "garde")
	for c in [["direct", "Hit_RightFist"], ["crochet", "Hit_LeftFist"], ["high_kick", "Hit_LeftShin"], ["high_kick", "Hit_LeftFoot"], ["genou", "Hit_RightKnee"]]:
		pose(a, c[0]); b.node.position = Vector3(30, 0, 30); await ticks(4); var h: Area3D = a.hit[c[1]]; arm(h, true); var res := []
		for d in [1.4, 1.2, 1.0, .8, .6]:
			b.node.position = Vector3(a.at(h).x, 0, d); await ticks(4); res.append("%.1f m : %s" % [d, ", ".join(h.get_overlapping_areas().filter(func(q): return b.hurt.values().has(q)).map(func(q): return String(q.name).trim_prefix("Hurt_")))])
		b.node.position = Vector3(0, 0, 3.0); await ticks(4); var far := h.get_overlapping_areas().filter(func(q): return b.hurt.values().has(q)).size(); arm(h, false)
		print("VOLT INFO  ", c[0], " / ", c[1], " -> ", " | ".join(res), " | 3 m : ", far, " contact")
	# 5. délai entre l'activation et la détection
	pose(a, "repos"); await ticks(3); b.node.rotation.y = 0; pose(b, "repos"); b.node.position = Vector3.ZERO; await ticks(3); b.node.position = a.at(fist) - b.at(b.hurt["Hurt_Head"]); await ticks(4)
	arm(fist, true); var lag := 0
	while lag < 10 and not a.vol.contacts("RightFist").has(b.hurt["Hurt_Head"]): await physics_frame; lag += 1
	print("VOLT INFO  delai de detection apres activation : ", lag, " tick(s) physique(s) a ", Engine.physics_ticks_per_second, " Hz"); arm(fist, false)
	var q := PhysicsShapeQueryParameters3D.new(); q.collide_with_areas = true; q.collide_with_bodies = false; q.collision_mask = fist.collision_mask; var sh: CollisionShape3D = fist.get_node("Shape1"); q.shape = sh.shape; q.transform = sh.global_transform
	var direct := root.world_3d.direct_space_state.intersect_shape(q, 32).any(func(r): return r.collider == b.hurt["Hurt_Head"])
	ok(direct, "requete directe intersect_shape : contact lu immediatement, sans attendre")
	# 6. effet tunnel : poing lancé à travers la tête, plusieurs phases de départ
	arm(fist, true); var target := b.node.position; var line := []
	for sp in [5, 10, 15, 20, 25, 30, 40]:
		var seen := 0; const N := 8
		for k in N:
			var step: float = sp / 60.0; b.node.position = target + Vector3(0, 0, 1.2 + step * k / N); await ticks(3); var got := false
			while b.node.position.z > target.z - 1.0: b.node.position.z -= step; await physics_frame; got = got or fist.get_overlapping_areas().has(b.hurt["Hurt_Head"])
			seen += int(got)
		line.append("%d m/s : %d/%d" % [sp, seen, N])
	print("VOLT INFO  poing traversant la tete a 60 Hz -> ", " | ".join(line)); arm(fist, false)
	print("VOLT bilan : ", "TOUT EST OK" if fails == 0 else "%d ECHEC(S)" % fails); quit(fails)
