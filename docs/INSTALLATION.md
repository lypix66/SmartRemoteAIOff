# Installer SmartRemote AI sur le Samsung Galaxy S24

1. Sur GitHub, ouvre le dépôt, puis **Actions → Build APK**. Choisis le dernier build réussi (coche verte) et télécharge l'artefact **SmartRemoteAI-debug-apk**. C'est un fichier ZIP qui contient `app-debug.apk`.
2. Copie `app-debug.apk` sur le téléphone, ou télécharge-le directement depuis le téléphone.
3. Ouvre le fichier sur le S24. Android demande d'autoriser l'installation depuis cette source (*Mes fichiers* ou *Chrome*) : accepte.
4. Si **Auto Blocker** de Samsung est activé (Paramètres → Sécurité et confidentialité → Auto Blocker), désactive-le le temps de l'installation.
5. Play Protect peut signaler une « application inconnue » : choisis **Plus de détails → Installer quand même**. L'APK de test est signé avec une clé de debug, pas avec un compte Play Store.

L'application ne demande **aucune permission sensible** : ni localisation, ni contacts, ni micro. Elle utilise seulement l'accès réseau local et le multicast Wi-Fi.

## Mise à jour
Installe simplement la nouvelle APK par-dessus l'ancienne. Les TV appairées sont conservées tant que la clé de signature reste la même. Un APK provenant d'un autre build CI peut être signé avec une autre clé de debug : il faut alors désinstaller l'ancienne version, puis refaire l'appairage.
