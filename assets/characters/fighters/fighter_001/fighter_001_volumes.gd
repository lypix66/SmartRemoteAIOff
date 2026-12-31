extends Node3D
## Volumes de fighter_001 : à placer comme enfant direct du Skeleton3D. Ne contient AUCUNE règle de combat.
## 21 hurtboxes toujours touchables (groupe "hurtbox"), 10 hitboxes éteintes par défaut (groupe "hitbox").
## Chaque Area3D porte deux métadonnées : zone (&"Head", &"Fist"...) et side (&"Left", &"Right" ou vide).

## Allume une hitbox : arm(&"LeftFist"), arm(&"RightShin")... Noms : Fist, Elbow, Knee, Shin, Foot précédés du côté.
func arm(hit: StringName) -> void: _set_hit(hitbox(hit), true)

## Éteint une hitbox.
func disarm(hit: StringName) -> void: _set_hit(hitbox(hit), false)

## Éteint tout (fin d'attaque, KO, esquive...).
func disarm_all() -> void:
	for a in find_children("Hit_*", "Area3D", true, false): _set_hit(a, false)

func hitbox(hit: StringName) -> Area3D: return find_child("Hit_" + hit, true, false) as Area3D
func hurtbox(zone: StringName) -> Area3D: return find_child("Hurt_" + zone, true, false) as Area3D

## Rend une zone intouchable (ou de nouveau touchable), sans affecter les autres.
func set_vulnerable(zone: StringName, on: bool) -> void: hurtbox(zone).set_deferred(&"monitorable", on)

## Hurtboxes adverses touchées en ce moment par une hitbox allumée. Les volumes du combattant lui-même sont ignorés.
func contacts(hit: StringName) -> Array[Area3D]:
	var out: Array[Area3D] = []; var h := hitbox(hit)
	if h.monitoring:
		for a in h.get_overlapping_areas():
			if a.is_in_group(&"hurtbox") and not is_ancestor_of(a): out.append(a)
	return out

func _set_hit(h: Area3D, on: bool) -> void:   # les deux réglages comptent : le coût au repos dépend de l'un ou de l'autre selon le moteur physique
	h.set_deferred(&"monitoring", on); (h.get_node(^"Shape1") as CollisionShape3D).set_deferred(&"disabled", not on)
