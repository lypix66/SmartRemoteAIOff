extends SceneTree
## Étape E3 : le shader réel est comparé, pixel par pixel et en millimètres, au modèle Python (maillage statique déformé d'avance).
## Aussi : au repos, le nouveau matériau doit donner la même image que le matériau standard validé à l'étape B.
## godot --path <projet_test> --rendering-method mobile -s 18_godot_check_shader.gd [-- repos,ventre,joue...]
const D := "res://assets/characters/fighters/fighter_001/"
const POS := "shader_type spatial;\nrender_mode unshaded, %s;\nvarying vec3 q;\n%s\nvoid fragment() { ALBEDO = (q + vec3(0.6, 0.1, 0.4)) * vec3(0.8, 0.5, 1.2); }"
var fails := 0
func V(a: Array) -> Vector4: return Vector4(a[0], a[1], a[2], a[3])
func bin(p: String) -> PackedVector3Array:
	var f := FileAccess.get_file_as_bytes(p).to_float32_array(); var o := PackedVector3Array(); o.resize(f.size() / 3)
	for i in o.size(): o[i] = Vector3(f[3 * i], f[3 * i + 1], f[3 * i + 2])
	return o
func _init() -> void:
	await process_frame
	var vp := SubViewport.new(); vp.size = Vector2i(560, 760); vp.use_hdr_2d = true; vp.render_target_update_mode = SubViewport.UPDATE_ALWAYS; vp.own_world_3d = true; root.add_child(vp)
	var env := WorldEnvironment.new(); env.environment = Environment.new(); env.environment.background_mode = Environment.BG_COLOR; env.environment.background_color = Color.BLACK; env.environment.tonemap_mode = Environment.TONE_MAPPER_LINEAR; vp.add_child(env)
	env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR; env.environment.ambient_light_color = Color.WHITE; env.environment.ambient_light_energy = .3
	var l := DirectionalLight3D.new(); l.rotation_degrees = Vector3(-35, -35, 0); vp.add_child(l)
	var cam := Camera3D.new(); cam.projection = Camera3D.PROJECTION_ORTHOGONAL; cam.size = 1.95; vp.add_child(cam); cam.make_current()
	var n: Node3D = (load("res://fighter_001_rig_test.glb") as PackedScene).instantiate(); vp.add_child(n); var sk: Skeleton3D = n.find_children("*", "Skeleton3D", true, false)[0]; var ms := {}
	for m in sk.get_children(): if m is MeshInstance3D: ms[String(m.name)] = m
	var views := {"face": Vector3(0, .92, 4), "profil": Vector3(4, .92, 0), "trois_quarts": Vector3(-2.8, .92, 2.8), "dos": Vector3(0, .92, -4)}
	var only := OS.get_cmdline_user_args()[0].split(",") if not OS.get_cmdline_user_args().is_empty() else PackedStringArray()
	var shot := func(v: String) -> PackedFloat32Array:
		cam.look_at_from_position(views[v], Vector3(0, .92, 0)); for i in 3: await process_frame
		var im := vp.get_texture().get_image(); im.convert(Image.FORMAT_RGBAF); return im.get_data().to_float32_array()
	# A. fidélité du matériau au repos
	var ref := {}; for v in views: ref[v] = await shot.call(v)
	var re: SkeletonModifier3D = load(D + "fighter_001_reaction.gd").new(); re.auto_flex = false; sk.add_child(re); await process_frame
	if only.is_empty() or "repos" in only:
		for v in views:
			var im: PackedFloat32Array = await shot.call(v); var o: PackedFloat32Array = ref[v]; var mx := 0.0; var sum := 0.0; var c := 0
			for i in range(0, im.size(), 12):
				if o[i] + o[i + 1] < .001: continue
				var d := maxf(absf(o[i] - im[i]), maxf(absf(o[i + 1] - im[i + 1]), absf(o[i + 2] - im[i + 2]))); mx = maxf(mx, d); sum += d; c += 1
			print("SHADER meme image au repos, ", v, " : ecart moyen %.5f, max %.4f (sur 1.0)" % [sum / c, mx]); if sum / c > .002: fails += 1
	# B. positions déformées
	re.active = false; var stat := {}; var maps := {}; var live := {}
	for k in ms:
		var m: MeshInstance3D = ms[k]; var ar := m.mesh.surface_get_arrays(0); var rest := bin("res://exp_repos_%s.bin" % k); var g := {}; const S := .002
		for i in rest.size(): var c := Vector3i((rest[i] / S).floor()); if not g.has(c): g[c] = []
		for i in rest.size(): g[Vector3i((rest[i] / S).floor())].append(i)
		var mp := PackedInt32Array()
		for p in ar[Mesh.ARRAY_VERTEX]:
			var c := Vector3i((p / S).floor()); var bd := 9.0; var bi := -1
			for x in 3: for y in 3: for z in 3: for i in g.get(c + Vector3i(x - 1, y - 1, z - 1), []): var d: float = p.distance_to(rest[i]); if d < bd: bd = d; bi = i
			mp.append(bi)
		maps[k] = mp; var cull := "cull_disabled" if k == "Shorts" else "cull_back"
		var s := Shader.new(); s.code = POS % [cull, "void vertex() { q = VERTEX; }"]; var mt := ShaderMaterial.new(); mt.shader = s; var mi := MeshInstance3D.new(); mi.material_override = mt; vp.add_child(mi); stat[k] = mi
		var s2 := Shader.new(); s2.code = POS % [cull, "#include \"" + D + "fighter_001_deform.gdshaderinc\"\nvoid vertex() { float t; deform_tissue(VERTEX, NORMAL, TANGENT, UV2, CUSTOM0, t); q = VERTEX; }"]; var m2 := ShaderMaterial.new(); m2.shader = s2; m.set_surface_override_material(0, m2); live[k] = m2
	var cases: Dictionary = JSON.parse_string(FileAccess.get_file_as_string("res://deform_cases.json"))
	for c in cases:
		if not only.is_empty() and not c in only: continue
		var e: Dictionary = cases[c]; var arr := {}
		for q in ["a", "b", "c", "muscle"]:
			var t := PackedVector4Array()
			for i in e[q]: t.append(V(i))
			t.resize(16 if q == "muscle" else 4); arr[q] = t
		for k in ms:
			for q in ["a", "b", "c"]: live[k].set_shader_parameter("impact_" + q, arr[q])
			live[k].set_shader_parameter("muscle", arr.muscle); live[k].set_shader_parameter("impact_count", e.a.size())
			var pos := bin("res://def_%s_%s.bin" % [c, k]); var src: Array = ms[k].mesh.surface_get_arrays(0); var v := PackedVector3Array(); for i in maps[k]: v.append(pos[i])
			var o := []; o.resize(Mesh.ARRAY_MAX); o[Mesh.ARRAY_VERTEX] = v; o[Mesh.ARRAY_INDEX] = src[Mesh.ARRAY_INDEX]; var am := ArrayMesh.new(); am.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, o); stat[k].mesh = am
		var worst := 0.0; var sum := 0.0; var cnt := 0; var edge := 0
		for w in views:
			for k in ms: ms[k].visible = false; stat[k].visible = true
			var a: PackedFloat32Array = await shot.call(w)
			for k in ms: ms[k].visible = true; stat[k].visible = false
			var b: PackedFloat32Array = await shot.call(w)
			for y in range(0, 760, 3): for x in range(0, 560, 3):
				var i := (y * 560 + x) * 4; var ga := a[i + 1]; var gb := b[i + 1]; if ga < .01 and gb < .01: continue
				if ga < .01 or gb < .01: edge += 1; continue
				var d := Vector3((a[i] - b[i]) / .8, (ga - gb) / .5, (a[i + 2] - b[i + 2]) / 1.2).length() * 1000.0
				if d > 12.0: edge += 1; continue      # bord de silhouette : le pixel tombe sur une autre surface
				worst = maxf(worst, d); sum += d; cnt += 1
		print("SHADER cas %-17s ecart shader / Python : moyen %.3f mm, max %.2f mm sur %d pixels (bords ignores : %.2f%%)" % [c, sum / cnt, worst, cnt, 100.0 * edge / cnt]); if sum / cnt > .5 or edge > cnt * .01: fails += 1
	print("SHADER bilan : ", "TOUT EST OK" if fails == 0 else "%d ECHEC(S)" % fails); quit(fails)
