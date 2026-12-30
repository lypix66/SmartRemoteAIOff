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

## Version 1.4.0 : détection et reconnexion
| Situation | Avant | Maintenant |
|---|---|---|
| Fire TV sur le réseau | Son annonce mDNS (`_amzn-wplay._tcp`) n'était pas écoutée | Écoutée |
| La box bloque les annonces (mDNS/SSDP) | TV invisible | Balayage direct des adresses du réseau |
| La TV ne répond pas à la première vérification | « Non compatible » jusqu'à la fin | 3 essais, puis « Toucher pour réessayer » |
| TV qui garde la connexion HTTP ouverte | Bonne réponse ignorée (délai dépassé) | Réponse lue |
| Fire TV dont le service DIAL ne répond pas (1.4.1) | Indétectable, alors que les commandes marchaient | Détectée par son service de commande (port 8080) |
| Wi-Fi sans Internet, données mobiles actives | Recherche envoyée sur la 4G/5G | Tout passe par le Wi-Fi |
| La box donne une autre adresse IP à la TV | Échec permanent | TV retrouvée par son identité (Android TV, Fire TV, Roku) |
| TV en cours de démarrage | « Il faut refaire l'appairage » à tort | Nouveaux essais avant de conclure |
| Le Wi-Fi revient après une coupure | Il fallait appuyer sur « Réessayer » | Reconnexion immédiate |

Testé automatiquement avec de fausses TV sur le réseau local de la machine de compilation. **Pas encore testé sur une vraie TV.**

Limites qui restent : une TV dont le Wi-Fi est coupé en veille, un Wi-Fi invité ou une box qui isole les appareils entre eux ne peuvent pas être contournés par l'application.
