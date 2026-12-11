<p align="center">
  <img src="docs/icon.png" width="112" alt="Icône de l’application HTML Cleaner">
</p>

<h1 align="center">HTML Cleaner</h1>

<p align="center">
  <b>Lit le HTML complet de n’importe quelle page web via le test des résultats enrichis de Google et l’enregistre en TXT, PDF ou Samsung Notes</b><br>
  HTML complet · Aperçu local · TXT / PDF / SDOCX · 11 langues
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/badge/License-Apache--2.0-blue"></a>
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 3.0" src="https://img.shields.io/badge/Version-3.0-success"></a>
  <img alt="Internet: Google Rich Results Test and page resources" src="https://img.shields.io/badge/Internet-Rich%20Results%20Test%20%2B%20page%20resources-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <b>Français</b> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

HTML Cleaner ouvre une page web dans le test des résultats enrichis de Google, directement dans l’application, lit le HTML rendu <b>complet</b> depuis cette page – sans presse-papiers, contrôlé par SHA-256 – l’affiche localement et l’exporte en texte brut, en vrai PDF texte ou en fichier Samsung Notes. Rien n’est retiré : tout le document fourni par Google est conservé.

**Téléchargement :** l’APK se trouve sur la [page des versions](../../releases/latest). Nécessite Android 10 ou plus récent.

<p align="center">
  <img src="docs/screenshots/fr/1-language.png" width="150" alt="Choix de la langue au premier démarrage">
  <img src="docs/screenshots/fr/2-import.png" width="150" alt="Import avec progression et durée">
  <img src="docs/screenshots/fr/3-export.png" width="150" alt="Formats d’export et options PDF">
  <img src="docs/screenshots/fr/4-settings.png" width="150" alt="Paramètres avec liste des langues repliée">
  <img src="docs/screenshots/fr/5-debug.png" width="150" alt="Journal de débogage avec options de durée">
</p>

## Fonctionnalités

- **Mode automatique** – saisit l’URL, lance le test, ouvre « Afficher la page testée → HTML » et lit tout le code par blocs contrôlés (128–512 Kio).
- **Solutions manuelles** – utiliser soi-même la page Google, prendre le HTML du presse-papiers, coller du code ou ouvrir un fichier .html/.htm/.txt ; partager une URL depuis le navigateur.
- **Aperçu local** du document complet (JavaScript désactivé par défaut, publicité et pistage bloqués au niveau des requêtes).
- **Exports** : TXT dans l’ordre du document, PDF vectoriel avec texte sélectionnable (A4 portrait/paysage/automatique, marges, échelle, en-tête) et vrais fichiers Samsung Notes (texte modifiable avec images, ou images de page).
- **Progression** avec pourcentage, temps écoulé et temps restant estimé – aussi dans la notification.
- **Travail en arrière-plan** dans un service de premier plan avec bouton d’annulation ; arrêt propre à la limite de 6 heures d’Android.
- **Journal de débogage** (.txt) : 24 heures après l’installation, puis la première minute après chaque démarrage ; durée réglable, journalisation permanente ou immédiate. Aucun mot de passe, cookie ni jeton.
- **11 langues** avec écran de choix au premier démarrage ; **Réinitialiser** et **Quitter** sur chaque écran.

## Utilisation

1. Collez une URL ou partagez-la depuis le navigateur vers l’application.
2. Touchez **Traiter automatiquement**. Si Google demande un consentement ou une vérification de sécurité, faites-le vous-même – l’application continue ensuite.
3. L’aperçu s’ouvre automatiquement.
4. Choisissez **Exporter**, sélectionnez TXT, PDF et/ou SDOCX et touchez **Lancer l’export**.

## Compiler depuis les sources

Nécessite JDK 17+ et Android SDK 36.

```
./gradlew testGithubDebugUnitTest
./gradlew assembleGithubRelease   # app/build/outputs/apk/github/release/
```

Les builds de version sont signés avec `signing/github-signing.properties` s’il existe, sinon avec la clé de débogage locale.

## Plus d’informations

[Historique des versions](CHANGELOG.md) · [Limites connues](KNOWN_LIMITATIONS.md) · [Bibliothèques tierces](THIRD_PARTY_NOTICES.md) (en anglais)

## Licence

Apache License 2.0 – voir [LICENSE](LICENSE).

<sub>« Google », « Rich Results Test » et « Samsung Notes » sont des marques de leurs propriétaires. Ce projet n’est pas affilié à Google ni à Samsung. Il traite uniquement le HTML que le test des résultats enrichis montre à l’utilisateur et ne contourne ni CAPTCHA, ni connexion, ni autre protection.</sub>
