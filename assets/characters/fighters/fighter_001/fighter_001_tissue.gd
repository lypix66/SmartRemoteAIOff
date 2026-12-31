extends RefCounted
## GÉNÉRÉ par scripts/16_tissues.py : ne pas modifier à la main (sources : scripts/f001_tissue.py).

## Groupes musculaires : nom, os d'ancrage, point d'ancrage (repère de l'os), gonflement maximal (m). Rang = numéro lu par le shader.
const MUSCLES := [
	[&"Abs", &"Spine", Vector3(-0, 0.0616, 0.1556), 0.0045],
	[&"LeftPec", &"UpperChest", Vector3(0.088, 0.0343, 0.1693), 0.0075],
	[&"RightPec", &"UpperChest", Vector3(-0.088, 0.0343, 0.1693), 0.0075],
	[&"LeftBiceps", &"LeftUpperArm", Vector3(-0.007, 0.1541, 0.0302), 0.0125],
	[&"RightBiceps", &"RightUpperArm", Vector3(0.007, 0.1541, 0.0302), 0.0125],
	[&"LeftTriceps", &"LeftUpperArm", Vector3(0.0096, 0.1447, -0.0359), 0.008],
	[&"RightTriceps", &"RightUpperArm", Vector3(-0.0096, 0.1447, -0.0359), 0.008],
	[&"LeftDelt", &"LeftShoulder", Vector3(0.0107, 0.2043, 0.0231), 0.005],
	[&"RightDelt", &"RightShoulder", Vector3(-0.0107, 0.2043, 0.0231), 0.005],
	[&"LeftQuad", &"LeftUpperLeg", Vector3(-0.0099, 0.2298, 0.0801), 0.01],
	[&"RightQuad", &"RightUpperLeg", Vector3(0.0099, 0.2298, 0.0801), 0.01],
	[&"LeftHam", &"LeftUpperLeg", Vector3(-0.0099, 0.2386, -0.0546), 0.007],
	[&"RightHam", &"RightUpperLeg", Vector3(0.0099, 0.2386, -0.0546), 0.007],
	[&"LeftCalf", &"LeftLowerLeg", Vector3(0.0236, 0.1691, 0.07), 0.01],
	[&"RightCalf", &"RightLowerLeg", Vector3(-0.0236, 0.1691, 0.07), 0.01],
]

## Impact à pleine force par zone : rayon (m), profondeur (m, souplesse 1), enveloppement.
const IMPACTS := {
	&"Head": Vector3(0.06, 0.022, 0.9),
	&"Neck": Vector3(0.055, 0.018, 0.7),
	&"Torso": Vector3(0.105, 0.042, 0.8),
	&"Abdomen": Vector3(0.12, 0.052, 0.7),
	&"Pelvis": Vector3(0.105, 0.045, 0.6),
	&"Shoulder": Vector3(0.075, 0.035, 0),
	&"UpperArm": Vector3(0.065, 0.03, 0),
	&"Forearm": Vector3(0.055, 0.025, 0),
	&"Hand": Vector3(0.04, 0.01, 0),
	&"Thigh": Vector3(0.1, 0.045, 0),
	&"Knee": Vector3(0.055, 0.02, 0),
	&"Shin": Vector3(0.06, 0.03, 0),
	&"Foot": Vector3(0.045, 0.01, 0),
}
