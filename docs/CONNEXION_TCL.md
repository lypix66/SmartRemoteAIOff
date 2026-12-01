# Connecter SmartRemote AI à une TV TCL (Google TV / Android TV)

## Préparer la TV (une seule fois)
1. **Même réseau** : la TV et le téléphone doivent être sur le **même Wi-Fi**. Évite le réseau « invité » et les box qui isolent les appareils (option « isolation AP » ou « isolation client »).
2. **Service de télécommande** : sur les Google TV TCL (gammes C, P, QM… depuis 2021), il est intégré. Sur les TCL Android TV plus anciennes, ouvre le **Play Store de la TV** et mets à jour **« Android TV Remote Service »**.
3. **Allumage à distance (facultatif)** : *Paramètres → Système → Alimentation et énergie*. Active **« Mise en marche via Wi-Fi/réseau »** ou **« Veille rapide »** (le nom varie selon le firmware). Sans ce réglage, la TV coupe son Wi-Fi en veille : on peut l'éteindre depuis le téléphone, mais pas la rallumer.
4. **Adresse IP** (utile en cas de problème) : *Paramètres → Réseau et Internet → nom du Wi-Fi*.

## Appairer
1. Lance SmartRemote AI. L'écran **Mes télévisions** cherche les TV pendant environ 12 secondes.
2. La TCL apparaît avec son nom et son IP. Attends la mention **« Compatible · toucher pour appairer »**.
   - Si elle n'apparaît pas, touche **Adresse IP** et saisis l'IP de la TV.
3. Touche la TV. Un **code de 6 caractères** (chiffres et lettres A à F) s'affiche sur l'écran de la TV.
4. Saisis-le puis appuie sur **Valider**. Une faute de frappe est détectée tout de suite et tu peux corriger.
5. Le statut passe à **« Connecté »** seulement quand la TV a confirmé la session. La télécommande est alors utilisable.

## Utilisation au quotidien
L'application se reconnecte toute seule à la dernière TV à chaque ouverture. Elle libère la connexion quand elle passe en arrière-plan, comme l'application Google TV.

## En cas de problème
| Message | Cause probable | Que faire |
|---|---|---|
| « La TV ne répond pas » | TV éteinte ou en veille profonde, mauvaise IP, Wi-Fi isolé | Allume la TV, vérifie son IP, lance **Diagnostic** |
| « La TV refuse la connexion » | Service Android TV Remote absent ou désactivé | Mets-le à jour depuis le Play Store de la TV |
| « Adresse injoignable » | Téléphone et TV sur des réseaux différents | Connecte les deux au même Wi-Fi |
| « La TV n'accepte pas ce téléphone » | Appairage effacé (réinitialisation de la TV, mise à jour) | **Ré-appairer** |
| « L'identité de la TV a changé » | Autre appareil sur cette IP, ou TV réinitialisée | **Ré-appairer** |
| « Code incorrect » | Faute de frappe | Retape le code ou demande un **nouveau code** |

L'écran **Diagnostic** (Paramètres → Diagnostic réseau) vérifie dans l'ordre : le Wi-Fi du téléphone, le sous-réseau, le port 6466, le port 6467 et la connexion TLS. Il indique précisément l'étape qui bloque.
