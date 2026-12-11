<p align="center">
  <img src="docs/icon.png" width="112" alt="App-Symbol von HTML Cleaner">
</p>

<h1 align="center">HTML Cleaner</h1>

<p align="center">
  <b>Liest das vollständige HTML jeder Webseite über Googles Test für Rich-Suchergebnisse aus und speichert es als TXT, PDF oder Samsung Notes</b><br>
  Vollständiges HTML · Lokale Vorschau · TXT / PDF / SDOCX · 11 Sprachen
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/badge/License-Apache--2.0-blue"></a>
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 3.0" src="https://img.shields.io/badge/Version-3.0-success"></a>
  <img alt="Internet: Google Rich Results Test and page resources" src="https://img.shields.io/badge/Internet-Rich%20Results%20Test%20%2B%20page%20resources-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.fr.md">Français</a> ·
  <b>Deutsch</b> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

HTML Cleaner öffnet eine Webseite im Google Rich Results Test direkt in der App, liest das <b>vollständige</b> gerenderte HTML aus dieser Seite aus – ohne Zwischenablage, mit SHA-256 geprüft –, rendert es lokal und exportiert es als reinen Text, echtes Text-PDF oder Samsung-Notes-Datei. Nichts wird weggeschnitten: Das ganze Dokument, das Google liefert, bleibt erhalten.

**Download:** Die APK liegt auf der [Releases-Seite](../../releases/latest). Benötigt Android 10 oder neuer.

<p align="center">
  <img src="docs/screenshots/de/1-language.png" width="150" alt="Sprachwahl beim ersten Start">
  <img src="docs/screenshots/de/2-import.png" width="150" alt="Import mit Fortschritt und Dauer">
  <img src="docs/screenshots/de/3-export.png" width="150" alt="Exportformate und PDF-Optionen">
  <img src="docs/screenshots/de/4-settings.png" width="150" alt="Einstellungen mit eingeklappter Sprachliste">
  <img src="docs/screenshots/de/5-debug.png" width="150" alt="Debug-Protokoll mit Zeitoptionen">
</p>

## Funktionen

- **Automatikmodus** – setzt die URL ein, startet den Test, öffnet „Getestete Seite anzeigen → HTML“ und liest den gesamten Code in geprüften Blöcken (128–512 KiB) aus.
- **Manuelle Wege** – Google-Seite selbst bedienen, HTML aus der Zwischenablage, Code einfügen oder eine .html/.htm/.txt-Datei öffnen; URL aus dem Browser teilen.
- **Lokale Vorschau** des vollständigen Dokuments (JavaScript standardmäßig aus, Werbung und Tracking auf Anfrage-Ebene blockiert).
- **Exporte**: TXT in Dokumentreihenfolge, Vektor-PDF mit markierbarem Text (A4 hoch/quer/automatisch, Ränder, Skalierung, Kopfzeile) und echte Samsung-Notes-Dateien (editierbarer Text mit Bildern oder Seitenbilder).
- **Fortschritt** mit Prozent, vergangener Zeit und geschätzter Restzeit – auch in der Benachrichtigung.
- **Hintergrundarbeit** in einem Vordergrunddienst mit Abbrechen-Knopf; sauberes Ende an der 6-Stunden-Grenze von Android.
- **Debug-Protokoll** (.txt): 24 Stunden nach der Installation, danach die erste Minute nach jedem Start; Dauer einstellbar, dauerhaft oder sofort. Keine Passwörter, Cookies oder Tokens.
- **11 Sprachen** mit Sprachwahl beim ersten Start; **Zurücksetzen** und **Beenden** auf jeder Seite.

## Bedienung

1. URL einfügen oder aus dem Browser an die App teilen.
2. **Automatisch verarbeiten** tippen. Verlangt Google eine Einwilligung oder Sicherheitsprüfung, diese selbst erledigen – danach geht es automatisch weiter.
3. Die Vorschau öffnet sich automatisch.
4. **Exportieren** wählen, TXT, PDF und/oder SDOCX ankreuzen und **Export starten** tippen.

## Aus dem Quellcode bauen

Benötigt JDK 17+ und Android SDK 36.

```
./gradlew testGithubDebugUnitTest
./gradlew assembleGithubRelease   # app/build/outputs/apk/github/release/
```

Release-Builds werden mit `signing/github-signing.properties` signiert, falls vorhanden, sonst mit dem lokalen Debug-Schlüssel.

## Weitere Informationen

[Änderungen](CHANGELOG.md) · [Bekannte Einschränkungen](KNOWN_LIMITATIONS.md) · [Fremdbibliotheken](THIRD_PARTY_NOTICES.md) (auf Englisch)

## Lizenz

Apache License 2.0 – siehe [LICENSE](LICENSE).

<sub>„Google“, „Rich Results Test“ und „Samsung Notes“ sind Marken ihrer Inhaber. Dieses Projekt steht in keiner Verbindung zu Google oder Samsung. Es verarbeitet nur das HTML, das der Rich Results Test dem Nutzer anzeigt, und umgeht keine CAPTCHAs, Anmeldungen oder anderen Schutzmaßnahmen.</sub>
