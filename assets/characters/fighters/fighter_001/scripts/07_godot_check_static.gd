extends SceneTree
## Étape B7 : contrôle du GLB statique dans Godot 4.8 (import, échelle, matériaux, LOD, rendu Mobile).
## godot --path <projet_test> --rendering-method mobile -s 07_godot_check_static.gd
func _init() -> void:
	var n: Node3D = (load("res://fighter_001_static.glb") as PackedScene).instantiate()
	root.add_child(n)
	await process_frame
	var box := AABB(); var tris := 0
	for m: MeshInstance3D in n.find_children("*", "MeshInstance3D", true, false):
		var b := m.global_transform * m.get_aabb(); box = b if box.size == Vector3.ZERO else box.merge(b)
		for s in m.mesh.get_surface_count():
			var t: int = m.mesh.surface_get_array_index_len(s) / 3; tris += t
			var lods: Array = RenderingServer.mesh_get_surface(m.mesh.get_rid(), s).get("lods", [])
			var mat: BaseMaterial3D = m.mesh.surface_get_material(s)
			print("GODOT ", m.name, " tris=", t, " lods=", lods.size(), " mat=", mat.resource_name, " albedo=", mat.albedo_texture.get_size(), " normal=", mat.normal_enabled and mat.normal_texture != null, " rough=", mat.roughness_texture != null, " ao=", mat.ao_enabled and mat.ao_texture != null, " cull=", mat.cull_mode, " fmt=", mat.albedo_texture.get_image().get_format())
	print("GODOT total_tris=", tris, " taille=", box.size, " base_y=", box.position.y, " centre=", box.get_center())
	var env := WorldEnvironment.new(); env.environment = Environment.new(); env.environment.background_mode = Environment.BG_COLOR
	env.environment.background_color = Color(.30, .32, .35); env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.environment.ambient_light_color = Color(.75, .82, .95); env.environment.ambient_light_energy = .30; env.environment.tonemap_mode = Environment.TONE_MAPPER_ACES; root.add_child(env)
	for d in [[Vector3(-35, -35, 0), .95, Color(1, .95, .88)], [Vector3(-20, 150, 0), .75, Color(.8, .88, 1)]]:
		var l := DirectionalLight3D.new(); l.rotation_degrees = d[0]; l.light_energy = d[1]; l.light_color = d[2]; l.shadow_enabled = true; root.add_child(l)
	var cam := Camera3D.new(); cam.fov = 30; root.add_child(cam); cam.make_current()
	for v in [["corps", Vector3(1.3, 1.25, 3.7), Vector3(0, .92, 0)], ["buste", Vector3(-.45, 1.5, 1.35), Vector3(0, 1.45, 0)]]:
		cam.look_at_from_position(v[1], v[2])
		for i in 5: await process_frame
		if DisplayServer.get_name() != "headless": root.get_texture().get_image().save_png("res://godot_%s.png" % v[0])
	quit()
