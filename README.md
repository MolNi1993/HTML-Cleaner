<p align="center">
  <img src="docs/icon.png" width="112" alt="HTML Cleaner app icon">
</p>

<h1 align="center">HTML Cleaner</h1>

<p align="center">
  <b>Reads the complete HTML of any web page via Google’s Rich Results Test and saves it as TXT, PDF or Samsung Notes</b><br>
  Full HTML · Local preview · TXT / PDF / SDOCX · 11 languages
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/badge/License-Apache--2.0-blue"></a>
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 3.1" src="https://img.shields.io/badge/Version-3.1-success"></a>
  <img alt="Internet: Google Rich Results Test and page resources" src="https://img.shields.io/badge/Internet-Rich%20Results%20Test%20%2B%20page%20resources-lightgrey">
</p>

<p align="center">
  <b>English</b> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

HTML Cleaner opens a web page in Google’s Rich Results Test inside the app, reads the <b>complete</b> rendered HTML directly from that page – no clipboard, checked with SHA-256 – renders it locally and exports it as plain text, a real text PDF or a Samsung Notes file. Nothing is cut away: the whole document Google delivers is kept.

**Download:** the APK is on the [Releases page](../../releases/latest). Requires Android 10 or later.

<p align="center">
  <img src="docs/screenshots/en/1-language.png" width="150" alt="Language selection on first start">
  <img src="docs/screenshots/en/2-import.png" width="150" alt="Import with progress and duration">
  <img src="docs/screenshots/en/3-export.png" width="150" alt="Export formats and PDF options">
  <img src="docs/screenshots/en/4-settings.png" width="150" alt="Settings with collapsed language list">
  <img src="docs/screenshots/en/5-debug.png" width="150" alt="Debug log with timing options">
</p>

## Features

- **Automatic mode** – enters the URL, starts the test, opens “View tested page → HTML” and reads the whole code in checked blocks (128–512 KiB).
- **Manual fallbacks** – operate the Google page yourself, take HTML from the clipboard, paste code or open an .html/.htm/.txt file; share a URL from your browser.
- **Local preview** of the full document (JavaScript off by default, ads and trackers blocked at request level).
- **Exports**: TXT in document order, vector PDF with selectable text (A4 portrait/landscape/automatic, margins, scale, header), and real Samsung Notes files (editable text with images, or page images).
- **Progress** with percentage, elapsed time and estimated remaining time – also in the notification.
- **Background work** in a foreground service with a cancel button; stops cleanly at Android’s 6-hour limit.
- **Debug log** (.txt): 24 hours after installation, then the first minute after each start; adjustable duration, permanent or instant logging. No passwords, cookies or tokens.
- **11 languages** with a language screen on first start; **Reset** and **Exit** on every screen.

## How to use

1. Paste a URL or share it from the browser to the app.
2. Tap **Process automatically**. If Google asks for consent or a security check, complete it yourself – the app then continues.
3. The preview opens automatically.
4. Choose **Export**, select TXT, PDF and/or SDOCX and tap **Start export**.

## Building from source

Requires JDK 17+ and Android SDK 36.

```
./gradlew testGithubDebugUnitTest
./gradlew assembleGithubRelease   # app/build/outputs/apk/github/release/
```

Release builds are signed with `signing/github-signing.properties` if present, otherwise with the local debug key.

## More information

[Changelog](CHANGELOG.md) · [Known limitations](KNOWN_LIMITATIONS.md) · [Third-party notices](THIRD_PARTY_NOTICES.md)

## Licence

Apache License 2.0 – see [LICENSE](LICENSE).

<sub>“Google”, “Rich Results Test” and “Samsung Notes” are trademarks of their owners. This project is not affiliated with Google or Samsung. It only processes the HTML that the Rich Results Test shows to the user and does not bypass CAPTCHAs, logins or other protections.</sub>
