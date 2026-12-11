<p align="center">
  <img src="docs/icon.png" width="112" alt="Значок приложения HTML Cleaner">
</p>

<h1 align="center">HTML Cleaner</h1>

<p align="center">
  <b>Считывает полный HTML любой веб-страницы через тест расширенных результатов Google и сохраняет его в TXT, PDF или Samsung Notes</b><br>
  Полный HTML · Локальный просмотр · TXT / PDF / SDOCX · 11 языков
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
  <a href="README.de.md">Deutsch</a> ·
  <b>Русский</b> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

HTML Cleaner открывает веб-страницу в тесте расширенных результатов Google прямо в приложении, считывает с этой страницы <b>полный</b> отрисованный HTML – без буфера обмена, с проверкой SHA-256 – отображает его локально и экспортирует в простой текст, настоящий текстовый PDF или файл Samsung Notes. Ничего не вырезается: весь документ, полученный от Google, сохраняется.

**Скачать:** APK находится на [странице релизов](../../releases/latest). Требуется Android 10 или новее.

<p align="center">
  <img src="docs/screenshots/ru/1-language.png" width="150" alt="Выбор языка при первом запуске">
  <img src="docs/screenshots/ru/2-import.png" width="150" alt="Импорт с прогрессом и длительностью">
  <img src="docs/screenshots/ru/3-export.png" width="150" alt="Форматы экспорта и параметры PDF">
  <img src="docs/screenshots/ru/4-settings.png" width="150" alt="Настройки со свёрнутым списком языков">
  <img src="docs/screenshots/ru/5-debug.png" width="150" alt="Журнал отладки с параметрами времени">
</p>

## Возможности

- **Автоматический режим** – вводит URL, запускает тест, открывает «Показать проверенную страницу → HTML» и считывает весь код проверенными блоками (128–512 КиБ).
- **Ручные варианты** – управлять страницей Google самостоятельно, взять HTML из буфера обмена, вставить код или открыть файл .html/.htm/.txt; поделиться URL из браузера.
- **Локальный просмотр** всего документа (JavaScript по умолчанию выключен, реклама и трекеры блокируются на уровне запросов).
- **Экспорт**: TXT в порядке документа, векторный PDF с выделяемым текстом (A4 книжная/альбомная/автоматически, поля, масштаб, заголовок) и настоящие файлы Samsung Notes (редактируемый текст с изображениями или изображения страниц).
- **Прогресс** в процентах, прошедшее и оставшееся время – и в уведомлении.
- **Фоновая работа** в приоритетном сервисе с кнопкой отмены; корректное завершение при 6-часовом лимите Android.
- **Журнал отладки** (.txt): 24 часа после установки, затем первая минута после каждого запуска; настраиваемая длительность, постоянная или немедленная запись. Без паролей, cookies и токенов.
- **11 языков** с выбором языка при первом запуске; **Сброс** и **Выход** на каждом экране.

## Как пользоваться

1. Вставьте URL или поделитесь им из браузера с приложением.
2. Нажмите **Обработать автоматически**. Если Google запросит согласие или проверку безопасности, выполните её сами – затем приложение продолжит.
3. Просмотр откроется автоматически.
4. Выберите **Экспорт**, отметьте TXT, PDF и/или SDOCX и нажмите **Начать экспорт**.

## Сборка из исходного кода

Требуются JDK 17+ и Android SDK 36.

```
./gradlew testGithubDebugUnitTest
./gradlew assembleGithubRelease   # app/build/outputs/apk/github/release/
```

Релизные сборки подписываются с помощью `signing/github-signing.properties`, если файл есть, иначе – локальным отладочным ключом.

## Дополнительная информация

[История изменений](CHANGELOG.md) · [Известные ограничения](KNOWN_LIMITATIONS.md) · [Сторонние библиотеки](THIRD_PARTY_NOTICES.md) (на английском)

## Лицензия

Apache License 2.0 – см. [LICENSE](LICENSE).

<sub>«Google», «Rich Results Test» и «Samsung Notes» являются товарными знаками их владельцев. Проект не связан с Google или Samsung. Он обрабатывает только HTML, который тест расширенных результатов показывает пользователю, и не обходит CAPTCHA, входы в систему и другие средства защиты.</sub>
