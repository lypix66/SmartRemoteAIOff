# Publier SmartRemote sur le Google Play Store – pas à pas

## Ce qui est déjà prêt
- ✅ L'application cible **Android 16 (API 36)**, obligatoire depuis le 31 août 2026.
- ✅ Le **bundle AAB signé** est produit automatiquement par GitHub Actions dès que les secrets de signature sont ajoutés (étape 1).
- ✅ La fiche, les descriptions, l'icône 512 px et l'image de présentation : `FICHE_PLAY_STORE.md`.
- ✅ La politique de confidentialité : `POLITIQUE_CONFIDENTIALITE.md`.
- ✅ Les réponses à « Sécurité des données », à la classification du contenu et au public cible : `FICHE_PLAY_STORE.md`.

## Étape 1 – Ajouter la clé de signature sur GitHub (5 min, une seule fois)
1. Ouvre le fichier `secrets-github.txt` que je t'ai envoyé.
2. Sur GitHub, va dans le dépôt → **Settings → Secrets and variables → Actions → New repository secret**.
3. Crée les 4 secrets indiqués dans le fichier (`SIGNING_KEY_ALIAS`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD`, `SIGNING_KEYSTORE_B64`).
4. Range `secrets-github.txt` et `upload.jks` en lieu sûr (Drive privé ou clé USB), puis supprime-les de tes téléchargements.
5. Relance le build : **Actions → Build APK → Run workflow**. L'artefact **SmartRemote-PlayStore-aab** contient `app-release.aab`.

## Étape 2 – Créer le compte développeur (25 $ une fois)
1. Va sur https://play.google.com/console et crée un compte **personnel**.
2. Paie les frais d'inscription de 25 $ et fais la vérification d'identité (pièce d'identité). Compte quelques jours.

## Étape 3 – Héberger la politique de confidentialité
Google exige une **URL publique**. La solution la plus simple : copie le texte de `POLITIQUE_CONFIDENTIALITE.md` dans une page Google Sites, un Google Doc partagé en « Tous les utilisateurs disposant du lien », ou un Gist GitHub public. Ajoute ton e-mail de contact.

## Étape 4 – Créer l'application dans la Play Console
1. **Créer une application** : nom « SmartRemote : Télécommande TV », langue français, Application, Gratuite.
2. **Tableau de bord → Configurer l'application** : remplis chaque section avec `FICHE_PLAY_STORE.md` (accès à l'application : « toutes les fonctionnalités sont disponibles sans restrictions », publicités : non, classification, public cible, sécurité des données, politique de confidentialité).
3. **Fiche principale du Store** : textes, icône, image de présentation, et 2 à 8 captures d'écran prises sur ton S24.

## Étape 5 – Test fermé obligatoire (14 jours)
Les nouveaux comptes personnels doivent faire tester l'appli par **au moins 12 testeurs pendant 14 jours d'affilée** avant de pouvoir publier en production.
1. **Tester → Test fermé → Créer un canal**, importe `app-release.aab`.
2. Ajoute les adresses Gmail de 12 personnes ou plus (amis, famille), puis envoie-leur le lien d'inscription au test.
3. Chacun doit accepter le test, installer l'appli depuis le Play Store **et la garder installée 14 jours**.
4. Après 14 jours : **Tableau de bord → Demander l'accès à la production**. Google pose quelques questions sur le test, puis examine l'appli (quelques jours).

## Étape 6 – Mises à jour
À chaque nouvelle version, j'augmente `versionCode` dans `app/build.gradle.kts`. Le build GitHub produit un nouvel AAB à importer dans la Play Console.

## Points d'attention
- **Nom** : j'ai retiré « AI » du nom affiché. L'appli n'utilise pas d'intelligence artificielle, et Google sanctionne les métadonnées trompeuses.
- **Marques** : ne mets pas les logos Fire TV, Google TV ou Roku dans l'icône ni dans les captures. Les noms peuvent apparaître dans la description pour indiquer la compatibilité, avec la mention « application non officielle » déjà rédigée.
- **Protocoles non officiels** : les API Fire TV et Android TV ne sont pas publiées par Amazon ou Google. Une mise à jour de leur côté peut casser une fonction. Il faudra alors une mise à jour de l'appli.
