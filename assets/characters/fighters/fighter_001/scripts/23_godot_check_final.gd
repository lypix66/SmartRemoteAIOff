extends SceneTree
## Étape F2 : contrôle du dossier livré, dans un projet Godot vide.  godot --path <projet> -s 23_godot_check_final.gd
const D := "res://assets/characters/fighters/fighter_001/"
var fails := 0
func ok(c: bool, t: String) -> void:
	print("FINAL ", "OK    " if c else "ECHEC ", t); if not c: fails += 1
func _init() -> void:
	await process_frame; var env := WorldEnvironment.new(); env.environment = Environment.new(); env.environment.background_mode = Environment.BG_COLOR; env.environment.background_color = Color(.20, .22, .26); env.environment.tonemap_mode = Environment.TONE_MAPPER_ACES
	env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR; env.environment.ambient_light_color = Color(.75, .82, .95); env.environment.ambient_light_energy = .3; root.add_child(env)
	for d in [[Vector3(-38, -40, 0), 1.0, Color(1, .95, .88)], [Vector3(-20, 140, 0), .7, Color(.8, .88, 1)]]: var l := DirectionalLight3D.new(); l.rotation_degrees = d[0]; l.light_energy = d[1]; l.light_color = d[2]; l.shadow_enabled = true; root.add_child(l)
	var ps: PackedScene = load(D + "fighter_001.tscn"); var f: Node3D = ps.instantiate(); root.add_child(f); var g: Node3D = ps.instantiate(); root.add_child(g); g.position.x = 1.3; g.rotation.y = -.5
	for i in 5: await physics_frame
	var sk: Skeleton3D = f.get_node("Fighter001_Rig/Skeleton3D"); var re = sk.get_node("Reaction"); var vol = sk.get_node("Volumes"); var tris := 0; var box := AABB(); var mem := 0
	for m: MeshInstance3D in sk.find_children("*", "MeshInstance3D", false, false):
		tris += m.mesh.surface_get_array_index_len(0) / 3; box = m.get_aabb() if box.size == Vector3.ZERO else box.merge(m.get_aabb()); var b: BaseMaterial3D = m.mesh.surface_get_material(0)
		for t in [["couleur", b.albedo_texture], ["normales", b.normal_texture], ["ORM", b.roughness_texture]]:
			var im: Image = t[1].get_image(); mem += im.get_data_size(); print("FINAL INFO  ", m.name, " ", t[0], " : ", t[1].get_size(), " format ", im.get_format(), " compresse=", im.is_compressed(), " mipmaps=", im.has_mipmaps()); if not im.is_compressed() or not im.has_mipmaps(): fails += 1
		ok(m.skin != null and m.get_surface_override_material(0) is ShaderMaterial and b.ao_texture != null, "%s : skinning, materiau complet et version deformable en place" % m.name)
	print("FINAL INFO  memoire des textures : %.1f Mo" % (mem / 1048576.0)); ok(tris == 23514, "%d triangles" % tris); ok(sk.get_bone_count() == 57, "%d os" % sk.get_bone_count()); ok(absf(box.size.y - 1.808) < .002 and absf(box.position.y) < .001, "taille %.3f m, pieds au sol" % box.size.y)
	ok(vol.find_children("Hurt_*", "Area3D", true, false).size() == 21 and vol.find_children("Hit_*", "Area3D", true, false).size() == 10, "21 hurtboxes et 10 hitboxes"); ok(sk.get_node("TwistDriver").setting_count == 4 and sk.get_node("Reaction").get_index() < sk.get_node("TwistDriver").get_index(), "os de torsion pilotes, apres les reactions")
	var tw := sk.find_bone("LeftUpperArmTwist"); var ua := sk.find_bone("LeftUpperArm"); var got := [0.0]; sk.skeleton_updated.connect(func(): var q: Quaternion = sk.get_bone_rest(tw).basis.get_rotation_quaternion().inverse() * sk.get_bone_pose_rotation(tw); got[0] = rad_to_deg(2 * atan2(q.y, q.w)))
	sk.set_bone_pose_rotation(ua, sk.get_bone_rest(ua).basis.get_rotation_quaternion() * Quaternion(Vector3.UP, deg_to_rad(60))); for i in 3: await physics_frame
	ok(absf(got[0] + 39.0) < .5, "bras tourne de 60 deg : os de torsion a %.1f deg (attendu -39)" % got[0]); sk.reset_bone_poses()
	var cam := Camera3D.new(); cam.fov = 34; root.add_child(cam); cam.make_current(); cam.look_at_from_position(Vector3(1.6, 1.3, 3.7), Vector3(.62, .95, 0)); for i in 4: await process_frame
	if DisplayServer.get_name() != "headless": root.get_texture().get_image().save_png("res://final.png")
	var h: Area3D = vol.hurtbox(&"Head"); re.impact(h, h.get_child(1).global_position + Vector3(0, .02, .1), Vector3(0, 0, -1), 1.0); for i in 5: await physics_frame
	ok(re._head.length() > .3 and g.get_node("Fighter001_Rig/Skeleton3D/Reaction")._head.length() == 0, "un coup fait reagir ce combattant, pas l'autre")
	print("FINAL bilan : ", "TOUT EST OK" if fails == 0 else "%d ECHEC(S)" % fails); quit(fails)
