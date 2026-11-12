# SmartRemote AI

Projet Android d’une télécommande locale pour les téléviseurs équipés du service Android TV Remote v2.

## Fonctions

- Recherche mDNS des TV Android sur le réseau, avec saisie manuelle de l’adresse IP.
- Appairage par le code à six caractères affiché sur la TV.
- Commandes directionnelles, OK, Retour, Accueil, volume, muet, menu et marche/veille.
- Raccourcis YouTube, Netflix et Prime Video lorsque la TV prend en charge les liens d’applications.
- Clé client conservée dans Android Keystore et certificat TV mémorisé pour les reconnexions.
- Interface sombre violette, sans publicité ni service cloud.

## Récupérer l’APK avec GitHub Actions

1. Décompresse l’archive sur ton PC.
2. Ouvre le dépôt GitHub `lypix66/SmartRemoteAI` si tu y as accès. S’il n’existe pas, crée un dépôt vide nommé `SmartRemoteAI`.
3. Dans la page du dépôt, sélectionne **Add file → Upload files**. Fais glisser tous les fichiers et dossiers décompressés, y compris `.github` (ne téléverse pas le ZIP comme un simple fichier), puis valide le commit sur `main`.
4. Ouvre **Actions → Build APK**. Quand le workflow est terminé, télécharge l’artefact `SmartRemoteAI-debug-apk` depuis la page du run.

Le workflow se lance à chaque commit sur `main` ou `master`. L’artefact est une APK debug signée pour l’installation manuelle et est conservé 14 jours. Installe-la sur le téléphone Android; rien n’est à installer sur la TV.

## Compilation locale facultative

Il faut Android Studio, JDK 17 et Android SDK 35. Ouvre ce dossier dans Android Studio et lance `:app:assembleDebug`, ou exécute `.\gradlew.bat :app:assembleDebug` depuis PowerShell. Le fichier généré est `app/build/outputs/apk/debug/app-debug.apk`.

## Appairer une TV TCL

Le téléphone et la télévision doivent être sur le même Wi-Fi. Active le service Android TV Remote sur la TV si ce réglage est disponible. Dans l’application, touche **Chercher** ou saisis l’adresse IP, puis **Appairer**. Recopie le code affiché sur la TV. Après l’appairage, **Connecter** rétablit la liaison.

## Compatibilité

Le protocole Android TV Remote v2 est documenté par des implémentations communautaires; Google ne publie pas de SDK tiers ni de spécification complète. La TV doit exposer son service Remote v2. La compatibilité avec le modèle et le firmware exacts de la TCL n’a pas encore été vérifiée sur la TV physique. Les raccourcis d’applications et la touche marche/veille dépendent aussi des capacités annoncées par le téléviseur.

Références techniques : [androidtvremote2](https://github.com/tronikos/androidtvremote2) et le [protocole d’appairage Android Open Source Project](https://android.googlesource.com/platform/external/google-tv-pairing-protocol/).
