# SmartRemote AI — Phase 1 : analyse technique et architecture

## 1. Point de départ : état du dépôt

Le dépôt contenait un prototype en un seul fichier (`MainActivity.kt`, ~600 lignes) :
UI Compose, découverte NSD, TLS, appairage, protobuf écrit à la main, tout est mélangé.

**Le dépôt ne pouvait pas compiler** : les fichiers étaient tous à la racine. Il n'y avait pas de dossier `app/` ni de
versions de plugins Gradle, et le workflow CI n'était pas dans `.github/workflows/`. La Phase 1 corrige cette structure
(voir §6). La logique protocole du prototype est globalement juste et servira de base. Elle a toutefois des défauts
identifiés au §4.

## 2. Le protocole Android TV Remote Service (v2)

C'est le protocole utilisé par l'application officielle « Google TV » sur téléphone. Il est fourni sur la TV par le
paquet système `com.google.android.tv.remote.service`, présent sur toutes les Google TV et la plupart des Android TV ≥ 9.
Google ne publie pas de spécification. Les références fiables sont les fichiers `.proto` rétro-ingénierés et les
implémentations open source `androidtvremote2` (Python, utilisée par Home Assistant) et `androidtv-remote` (Node).

### 2.1 Découverte
| Mécanisme | Rôle | Fiabilité |
|---|---|---|
| mDNS `_androidtvremote2._tcp` (Android NSD) | **Source principale.** Annonce le service remote v2, port 6466. TXT : `bt` (adresse BT), parfois le nom. | Fiable si le multicast passe sur le Wi-Fi |
| mDNS `_googlecast._tcp` | Identifie une TV Cast. Donne le nom convivial (`fn`) et le modèle (`md`). | Indice seulement, **pas** une preuve de compatibilité |
| SSDP/DIAL (`239.255.255.250:1900`, `urn:dial-multiscreen-org:service:dial:1`) | Nom et fabricant via `device-desc.xml` (port 8008). Fonctionne parfois quand mDNS est filtré. | Indice seulement |
| IP manuelle | Repli quand le multicast est bloqué | — |

**Règle de compatibilité** (exigence « ne pas considérer qu'une TV est compatible parce qu'elle répond ») : un appareil
n'est marqué *compatible* qu'après une **sonde active**, c'est-à-dire une poignée de main TLS réussie sur le port 6467
(appairage) ou 6466 (remote). Une annonce `_androidtvremote2` vaut « probablement compatible ». Un appareil vu seulement
via Cast ou DIAL est « à vérifier ». Une IP qui ne répond pas sur 6466/6467 est « non compatible ou en veille ».

### 2.2 Appairage (port 6467, TLS mutuel)
1. Le client génère une paire RSA 2048 et un certificat X.509 auto-signé, conservés de façon persistante.
2. TLS avec certificat client. Le certificat de la TV est auto-signé : on l'accepte au premier appairage, puis on
   l'**épingle** (le PIN sert d'authentification mutuelle).
3. Messages protobuf `OuterMessage{protocol_version=2,status=200}` préfixés par une longueur varint :
   `PairingRequest(10)` → `PairingRequestAck(11)` → `Options(20)` (encodage HEXADECIMAL, 6 symboles, rôle INPUT)
   → `Configuration(30)` → `ConfigurationAck(31)`. La TV affiche alors un code hexadécimal à 6 caractères.
4. Secret = `SHA-256(mod_client ‖ exp_client ‖ mod_TV ‖ exp_TV ‖ code[2..5])`. L'octet 0 du hash doit être égal à
   `code[0..1]`, ce qui permet de **valider le code localement** avant l'envoi. On envoie ensuite `Secret(40)` et on
   attend `SecretAck(41)`.
5. Pas de contournement possible : sans le code affiché, la TV refuse le certificat client sur le port 6466.

### 2.3 Session de commande (port 6466, TLS avec le même certificat client)
| Message (champ de `RemoteMessage`) | Sens | Usage |
|---|---|---|
| `remote_configure` (1) | TV ↔ client | Échange des capacités (bitmask de fonctions) et des infos appareil |
| `remote_set_active` (2) | TV ↔ client | Activation |
| `remote_error` (3) | TV → | Erreur |
| `remote_ping_request/response` (8/9) | TV ↔ | Keep-alive : **ne pas répondre ⇒ la TV coupe la connexion** (~ toutes les 5 s) |
| `remote_key_inject` (10) | → TV | `key_code` (KeyEvent Android) + `direction` (DOWN=1, UP=2, SHORT=3) |
| `remote_ime_key_inject` (20) | TV → | Un champ texte a le focus : donne `ime_counter`/`field_counter` et le texte courant |
| `remote_ime_batch_edit` (21) | → TV | **Saisie de texte** : remplace le contenu du champ (nécessite les compteurs reçus en 20) |
| `remote_ime_show_request` (22) | TV → | Ouverture/fermeture du clavier sur la TV |
| `remote_start` (40) | TV → | Session prête et état allumé/veille (`started`) → **seule preuve de « connecté »** |
| `remote_set_volume_level` (50) | TV → | Niveau, max, muet (utile pour l'UI) |
| `remote_app_link_launch_request` (90) | → TV | Ouvrir une URL ou un deep link d'application |

### 2.4 Correspondance avec les commandes demandées
| Commande | Implémentation | Remarque |
|---|---|---|
| Haut/Bas/Gauche/Droite/OK | KEYCODE_DPAD_* (19–23) | Universel |
| Retour / Accueil / Menu | KEYCODE_BACK 4 / HOME 3 / MENU 82 | MENU est souvent ignoré sur Google TV (TCL inclus) → à tester, sinon masquer |
| Play/Pause, avance/retour rapides | MEDIA_PLAY_PAUSE 85, FAST_FORWARD 90, REWIND 89 | Dépend de l'application au premier plan |
| Volume ± / Muet | VOLUME_UP 24 / DOWN 25 / VOLUME_MUTE 164 | Si audio par ARC/eARC, la TV relaie en CEC |
| Power | KEYCODE_POWER 26 | **Extinction** : OK. **Allumage** : seulement si la TV garde le réseau en veille (voir §3). Activé seulement si `remote_start` a été reçu |
| Touchpad | Gestes convertis en DPAD + ENTER | Le protocole v2 **n'a pas de pointeur/souris**. Le « touchpad » est donc un pavé de gestes, pas un curseur |
| Clavier | IME batch edit (20/21) | Ne fonctionne que si un champ texte a le focus sur la TV. Certaines applis (Netflix) utilisent leur propre clavier à l'écran → saisie impossible, on le signalera |
| Liens d'apps | App link (90) | YouTube/Netflix selon les applis installées |

## 3. Spécificités TCL et cas d'erreur

- **TCL Google TV** (gamme C/P/QM depuis 2021) : service remote v2 présent, appairage par code OK, identique à l'application
  Google TV.
- **TCL Android TV 9/11 plus anciennes** : le service peut être absent ou trop ancien. Il faut mettre à jour
  « Android TV Remote Service » depuis le Play Store de la TV. Sinon, aucun port 6466/6467 → « TV non compatible ».
- **Veille** : en veille profonde, le Wi-Fi est coupé. Il faut activer *Paramètres → Système → Alimentation et énergie →
  « Mise en marche via Wi-Fi/Réseau » / « Veille rapide »* (le nom varie selon le firmware). Sinon, la TV ne peut pas être
  allumée depuis le téléphone. Le Wake-on-LAN est souvent désactivé chez TCL : on le proposera en tentative, sans le garantir.
- **IP qui change (DHCP)** : on identifie la TV par l'empreinte SHA-256 de son certificat (et le nom mDNS), **pas** par
  l'IP. La rediscovery met l'IP à jour.
- **Réseaux différents / isolation AP / Wi-Fi invité** : mDNS ne voit rien et la connexion TCP vers 6466 expire.
  Le diagnostic vérifie : Wi-Fi actif, même sous-réseau /24 (IP et masque du téléphone vs IP de la TV), ping TCP 6466/6467,
  et différencie *timeout* (isolation ou TV éteinte) de *connection refused* (TV joignable mais service absent).
- **Mauvaise IP** : sonde TCP + TLS avec un message clair.
- **Échec d'appairage** : code invalide détecté localement (octet de contrôle), code expiré, annulation sur la TV (statut ≠ 200).
- **Connexion interrompue** : détection par fin de flux ou absence de ping pendant plus de 15 s. Reconnexion avec backoff
  exponentiel (1 → 30 s), pendant laquelle l'UI désactive les touches.
- **Samsung S24 (Android 14/15)** : NSD fonctionne. Un `MulticastLock` est nécessaire. Aucune permission de localisation
  n'est requise pour NSD. `NEARBY_WIFI_DEVICES` n'est pas requis pour mDNS. On utilise
  `NsdManager.registerServiceInfoCallback` sur API 34+ (résolution multiple) avec repli sur `resolveService`.

## 4. Défauts du prototype existant à corriger
1. **Clé Android Keystore sans `SIGNATURE_PADDING_RSA_PKCS1`/`PSS` ni `DIGEST_NONE`** : le handshake TLS avec certificat
   client risque d'échouer (« no suitable signature »). C'est le défaut le plus critique. Plan : clé Keystore avec paddings
   PKCS1 + PSS et digests NONE/SHA-256/SHA-512, avec un test réel sur S24 en Phase 3. Repli documenté : clé logicielle
   chiffrée par une clé AES du Keystore.
2. Certificat TV épinglé **par IP** → casse quand le DHCP change l'IP.
3. « Télé connectée » affiché sur `remote_start` : correct, mais l'état (veille/allumée) n'est pas exploité et `remote_error`
   n'est pas analysé.
4. Pas de détection de perte de ping, pas de reconnexion automatique.
5. Pas de saisie de texte (IME 20/21), pas de volume (50).
6. Bitmask de capacités demandées incomplet (il manque IME et volume).
7. Tout est dans l'UI, sans ViewModel ni tests.

## 5. Architecture cible

Un module `app` en Kotlin, avec MVVM, Coroutines/Flow, Hilt non retenu (injection manuelle par un `AppContainer`, plus simple
et suffisant) et Navigation Compose. Le code protocole est écrit en **Kotlin pur sans dépendance Android**, ce qui permet de
le tester en unitaire sur JVM.

```
com.lypix66.smartremoteai
├── core/                 Result/erreurs typées (SmartRemoteError), logger, dispatchers
├── protocol/             (Kotlin pur, testable JVM)
│   ├── proto/            Encodeur/décodeur protobuf minimal + framing varint
│   ├── pairing/          PairingMessages, PairingSecret (calcul + validation du code)
│   ├── remote/           RemoteMessages, KeyCode, Capabilities, ImeState
│   └── tls/              Fabrique SSLSocket (certificat client, épinglage par empreinte)
├── security/             ClientIdentity (Keystore), stockage chiffré des certificats TV
├── discovery/            NsdDiscovery (mDNS), SsdpDiscovery (DIAL), CompatibilityProbe, DiscoveryRepository
├── connection/           PairingSession, RemoteSession (lecture, ping, reconnexion), ConnectionManager
│                         → StateFlow<ConnectionState> : Disconnected / Connecting / Pairing / Connected(caps, powerOn) / Error
├── devices/              DeviceRepository (TV enregistrées : id = empreinte cert, nom, IP, dernière connexion)
├── data/                 DataStore (préférences, appareils), réglages
├── diagnostics/          NetworkDiagnostics (Wi-Fi, sous-réseau, sondes TCP/TLS, rapport lisible)
└── ui/
    ├── theme/            Noir profond, violet électrique, typographie, haptique
    ├── navigation/
    └── screens/          splash, onboarding, discovery, pairing, remote, touchpad, keyboard, devices, settings, diagnostics
                          (chaque écran : Screen composable + ViewModel, sans aucun code réseau)
```

Règles :
- L'UI n'observe que des `StateFlow` du ViewModel. Les ViewModels appellent les repositories et managers. Seul
  `connection/` et `discovery/` touchent aux sockets.
- **« Connecté » n'est affiché qu'après réception de `remote_start`.** Une touche n'est activée que si la capacité
  correspondante est négociée.
- Les commandes non supportées (Menu ignoré, IME non disponible, Power on impossible) sont marquées dans l'UI avec une
  explication.
- Pas de simulation : il n'y aura pas de « mode démo ». Les tests unitaires utilisent des vecteurs de test protobuf réels.

### Bibliothèques
Jetpack Compose (BOM), Navigation Compose, Lifecycle ViewModel Compose, DataStore, kotlinx-coroutines, et JUnit pour les
tests protocole. **Aucune bibliothèque protobuf** : le protocole utilise peu de messages, et l'encodeur manuel testé évite
protoc dans le build. Le choix de BouncyCastle sera fait en Phase 3 seulement si la génération du certificat client
l'exige.

## 6. Ce qui a été fait en Phase 1
- Analyse ci-dessus.
- Restructuration en projet Gradle valide : `settings.gradle.kts`, `build.gradle.kts` racine (AGP 8.7.3, Kotlin 2.1.0),
  `app/build.gradle.kts`, `app/src/main/...`, wrapper dans `gradle/wrapper/`, workflow dans `.github/workflows/`, `.gitignore`.
- La CI GitHub Actions compile l'APK sur chaque push (branches `claude/**` incluses).
- Le prototype est conservé tel quel dans `MainActivity.kt` comme base de travail. Il sera découpé selon l'architecture
  ci-dessus à partir de la Phase 2.

## 7. Plan des phases suivantes (rappel)
| Phase | Livrable vérifiable |
|---|---|
| 2 | Découverte mDNS + SSDP + IP manuelle + sonde de compatibilité + diagnostic réseau. Test : la TCL apparaît avec son IP et le statut « compatible (port 6467 TLS OK) » |
| 3 | Identité client Keystore, appairage par code, épinglage, reconnexion auto. Test : code affiché sur la TCL → appairage → `remote_start` reçu |
| 4 | Pavé directionnel + OK réellement transmis |
| 5 | Volume, muet, retour, accueil, menu, multimédia, power (selon capacités) |
| 6 | Touchpad à gestes + clavier IME |
| 7 | UI premium complète (splash, onboarding, animations, haptique) |
| 8 | Tests, corrections, APK, guides d'installation et de connexion TCL, matrice de compatibilité |

## 8. Limites d'environnement
L'environnement de développement cloud n'a pas accès au SDK Android (`dl.google.com` bloqué). La compilation de l'APK est
donc vérifiée par **GitHub Actions**. Les tests sur la TCL et le S24 physiques ne peuvent être faits que par toi : à chaque
phase, je fournirai une checklist de test précise.
