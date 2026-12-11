# Third-party libraries and licences

## Included in the app

| Library | Version | Licence |
| --- | --- | --- |
| Kotlin Standard Library | 2.2.21 | Apache License 2.0 |
| kotlinx.coroutines (core, android) | 1.10.2 | Apache License 2.0 |
| AndroidX Core KTX | 1.17.0 | Apache License 2.0 |
| AndroidX Activity Compose | 1.11.0 | Apache License 2.0 |
| AndroidX Lifecycle (runtime, viewmodel, compose, service) | 2.9.4 | Apache License 2.0 |
| AndroidX Navigation Compose | 2.9.5 | Apache License 2.0 |
| Jetpack Compose (BOM 2025.10.01: UI, Material 3, Material Icons Extended) | – | Apache License 2.0 |
| AndroidX WebKit | 1.14.0 | Apache License 2.0 |
| AndroidX WorkManager | 2.10.5 | Apache License 2.0 |
| AndroidX DocumentFile | 1.1.0 | Apache License 2.0 |
| jsoup | 1.21.2 | MIT License |
| OkHttp / Okio | 4.12.0 / 3.x | Apache License 2.0 |

## Tests only

| Library | Licence |
| --- | --- |
| JUnit 4.13.2 | Eclipse Public License 1.0 |
| org.json (JVM tests) | JSON License / Public Domain |
| AndroidX Test (runner, ext-junit, core) | Apache License 2.0 |
| kotlinx-coroutines-test | Apache License 2.0 |

## SDOCX format

The SDOCX implementation (`SdocxBuilder`, `SdocxValidator`) was written independently. Knowledge of
the binary format (archive layout, frames, hash chain, end tag) comes from the public
reverse-engineering documentation of the project **twangodev/sdocx**
(https://github.com/twangodev/sdocx, `docs/reverse-engineering/file-format.md`); no code was taken
from it.

The test files `app/src/test/resources/sdocx/01-basic-formatting.sdocx` and `03-image-placement.sdocx`
come from the dataset **sdocx-compatibility** by twangodev
(https://huggingface.co/datasets/twangodev/sdocx-compatibility), licence **CC BY 4.0**. They are used
only by the unit tests and are not part of the APK.

## Trademarks

"Google", "Google Search Console" and "Rich Results Test" are trademarks of Google LLC; "Samsung Notes"
is a trademark of Samsung Electronics. The app is not affiliated with either company.
