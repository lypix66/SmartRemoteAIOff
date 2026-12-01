# Compatibilité des fonctions

## Ce qui est vérifié automatiquement
- La **compilation** et les **tests unitaires** du protocole tournent sur GitHub Actions à chaque push. Ils vérifient le format binaire exact des messages (touches, ping, appairage, saisie de texte), le calcul du secret d'appairage, la validation du code et le calcul de sous-réseau.

## Ce qui n'a pas pu être testé sans le matériel
Je n'ai pas accès à ta TCL ni à ton S24. **Aucune commande n'a encore été testée sur une vraie TV.** Le protocole est implémenté d'après les implémentations de référence (androidtvremote2, utilisée par Home Assistant, et les fichiers `.proto` d'AOSP). Le tableau ci-dessous donne la compatibilité **attendue**. La colonne « À vérifier » sert de checklist pour ton test.

| Fonction | Attendu sur TCL Google TV | À vérifier |
|---|---|---|
| Découverte mDNS | ✅ | La TV apparaît avec « Compatible » |
| Ajout manuel par IP | ✅ | |
| Appairage par code | ✅ | Code affiché, puis « Connecté » |
| Reconnexion auto (fermer/rouvrir l'app) | ✅ | |
| Flèches + OK | ✅ | |
| Retour, Accueil | ✅ | |
| Volume ±, Muet | ✅ (relayé en CEC si barre de son) | Barre de volume affichée |
| Lecture/Pause, ⏩ ⏪ | ✅ selon l'appli | Tester dans YouTube |
| Menu | ⚠️ souvent sans effet sur Google TV | |
| Power : extinction | ✅ | |
| Power : allumage | ⚠️ seulement si la mise en marche réseau est active | |
| Touchpad (gestes en flèches) | ✅ | Le protocole n'a **pas de curseur** |
| Clavier | ⚠️ champs système (recherche Google TV, YouTube) | Netflix a son propre clavier : non pris en charge |
| Raccourcis YouTube / Netflix / Prime | ⚠️ selon les applis installées | |
| Wake-on-LAN | ❌ non implémenté (rarement actif chez TCL) | |

## Non pris en charge (limites du protocole)
- Pointeur ou souris, défilement libre.
- Saisie dans les applications qui dessinent leur propre clavier.
- Allumage d'une TV dont le Wi-Fi est coupé en veille.
- Les TV non Android : Roku TV, webOS, Tizen, et TCL sous Roku ou système propriétaire.

## Points de risque technique à surveiller pendant ton test
1. **Connexion sécurisée avec la clé matérielle du S24** : la clé est configurée pour les signatures PKCS#1 et PSS. Si l'appairage échoue avec « Échec de la connexion sécurisée », envoie-moi le message exact.
2. **Certificat du port 6466** : il est mémorisé à la première connexion après l'appairage, puis toute connexion avec un autre certificat est refusée.
3. **Clavier** : la sémantique d'insertion est reprise d'androidtvremote2. Si le texte apparaît en double ou est mal placé, signale-le.

Envoie-moi ce qui ne marche pas, avec le message affiché ou le résultat du **Diagnostic** : je corrigerai précisément.

## Protocoles pris en charge (v1.1)
L'application teste automatiquement chaque TV trouvée avec tous les protocoles, puis propose ceux qui répondent vraiment.

| Protocole | TV concernées | Préparation sur la TV | Appairage |
|---|---|---|---|
| Android TV Remote | Google TV / Android TV récentes | Aucune | Code à 6 caractères |
| Roku (port 8060) | **TCL Roku TV** | Paramètres → Système → Paramètres système avancés → Contrôle par applications mobiles → Accès réseau : *Par défaut* | Aucun |
| ADB réseau (port 5555) | Fire TV, anciennes TCL Android TV | Activer *Options pour les développeurs → Débogage ADB / réseau* | Accepter la demande affichée sur la TV |
| TCL nScreen (port 4123) | TCL non Android | Aucune | Aucun. **Expérimental** |
| Bluetooth | Android TV, Google TV, Fire TV (pas Roku) | Télécommandes et accessoires → Ajouter un accessoire | Appairage Bluetooth |

**Si rien ne marche** : lance *Paramètres → Diagnostic réseau* avec l'IP de la TV. La ligne « Ports de la TV » identifie son système. Envoie-la au développeur.
