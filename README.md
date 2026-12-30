# SmartRemote AI

Télécommande Android (Kotlin + Jetpack Compose) pour téléviseurs **Android TV / Google TV**. Elle utilise le protocole officiel **Android TV Remote Service v2**, le même que l'application Google TV. Tout passe par le réseau Wi-Fi local, sans cloud.

## Fonctions
- **Découverte** des TV par mDNS (`_androidtvremote2._tcp`, `_amzn-wplay._tcp`, `_googlecast._tcp`), SSDP/DIAL et **balayage des adresses du réseau** (utile quand la box bloque les annonces), ou par adresse IP saisie à la main.
  Une TV n'est déclarée **compatible qu'après une vraie connexion sécurisée** sur son port d'appairage (6467).
- **Appairage** par le code à 6 caractères affiché sur la TV. La clé privée du téléphone est générée et conservée dans **Android Keystore**.
  Le certificat de la TV est mémorisé : une TV usurpée est rejetée.
- **Télécommande** : flèches, OK, Retour, Accueil, Menu, Lecture/Pause, avance et retour rapides, Volume ±, Muet, Power, Recherche, Réglages, et raccourcis YouTube, Netflix et Prime.
- **Touchpad** à gestes : glisser pour se déplacer, tap pour OK, double tap configurable, appui long pour Retour.
- **Clavier** : envoie du texte dans le champ actif de la TV.
- **Appareils** : liste des TV, connexion, renommage, suppression, ré-appairage et état de connexion.
- **Reconnexion automatique** au démarrage et après une coupure, avec des délais croissants entre les tentatives. L'adresse IP est mise à jour si elle change.
- **Diagnostic réseau** pas à pas : Wi-Fi, sous-réseau, ports 6466/6467, TLS.
- L'état « Connecté » ne s'affiche **qu'après** le message `remote_start` de la TV.

## Documentation
- [Guide d'installation](docs/INSTALLATION.md)
- [Guide de connexion à une TV TCL](docs/CONNEXION_TCL.md)
- [Fonctions compatibles / incompatibles et tests à faire](docs/COMPATIBILITE.md)
- [Analyse technique et architecture](docs/PHASE1_ANALYSE_ARCHITECTURE.md)

## Compiler
- **GitHub Actions** : chaque push lance les tests unitaires et construit l'APK. L'artefact `SmartRemoteAI-debug-apk` se télécharge depuis l'onglet *Actions*.
- **En local** : Android Studio (JDK 17, SDK 35), puis `./gradlew :app:assembleDebug`. L'APK est créé dans `app/build/outputs/apk/debug/`.

## Architecture
```
protocol/     protobuf minimal, messages d'appairage et de commande (Kotlin pur, testé)
security/     identité client Keystore, connexions TLS mutuelles et épinglage
net/          suivi du Wi-Fi, balayage du réseau local
discovery/    mDNS (NSD), SSDP/DIAL, sonde de compatibilité
connection/   session d'appairage, ConnectionManager (keep-alive, reconnexion, commandes)
devices/      TV enregistrées          data/  réglages          diagnostics/  tests réseau
ui/           thème, composants, ViewModels (MVVM), écrans Compose
```

## Protocoles pris en charge
Android TV Remote v2, **Fire TV** (y compris les TV TCL Fire TV Edition), Roku ECP, ADB réseau, TCL nScreen (expérimental), Bluetooth HID.

## Crédits
- Protocole local Fire TV : documentation du projet [Firehose Remote](https://github.com/AustrianCanvasSociety/firehose-remote) (licence MIT).
- Protocole Android TV Remote v2 : [androidtvremote2](https://github.com/tronikos/androidtvremote2) et le protocole d'appairage d'AOSP.
