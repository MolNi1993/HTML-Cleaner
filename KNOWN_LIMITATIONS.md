# Known limitations

## Google Rich Results Test

- The automation works only through the DOM (ARIA attributes, visible labels, structure, known
  patterns) – never through screen coordinates. If Google changes its interface, the app pauses
  and writes a DOM snapshot to the debug log; continue manually and tap "Read HTML automatically now".
- Google may ask for consent (cookies) or a security check. These are deliberately not automated;
  the app waits until the user has completed them and then continues.
- The HTML is what Googlebot rendered. Content that Google itself does not receive (for example
  server-side paywalls) cannot be shown either.
- Usage limits of the Google tool (too many requests) are reported as Google errors.
- Google may ask for a sign-in before it runs a test. The app then pauses; sign in on Google's page or
  run the test in a browser and take the HTML from the clipboard.

## Rendering

- JavaScript is off by default. Pages that build their content with JavaScript may look incomplete
  → "Render again with JavaScript". With JavaScript on, page scripts may also hide content again.
- Web fonts and images are loaded from the network (images are also cached). Without a connection,
  external resources are missing; the text stays complete.

## PDF

- The export uses the WebView's Chromium print pipeline (`createPrintDocumentAdapter`) without a
  print dialog. The callback classes therefore live in the package `android.print`. Should a future
  Android version prevent this, the app automatically creates an image PDF (noted in the log).
- The print dialog's headers/footers are not available in this mode; title, URL and export date are
  inserted as a header on the first page.

## SDOCX (Samsung Notes)

- Samsung does not publish a specification. The files follow the public reverse-engineering
  documentation and were compared byte by byte with genuine Samsung Notes files. The app validates
  every container before reporting success. Opening the files in Samsung Notes itself should be
  checked on a Samsung device.
- The page split is estimated; Samsung Notes re-wraps the text when opening it.
- Formatting in "Text + images" mode: headings, paragraphs, lists ("•"/"1."), table rows (cells
  separated by "|"), quotes. Links are kept as text, not as clickable links.
- Very large images are scaled to 1080 px width; image formats Android cannot decode (e.g. some SVG)
  are skipped and logged.

## Memory / size

- Tested with documents up to 20 MB. The app uses `largeHeap`; on devices with very little RAM,
  extremely large pages can still be tight.

## Tests

- The unit tests run on the JVM (`./gradlew testGithubDebugUnitTest`). The instrumented tests
  (WebView, large documents, PDF) need a device or emulator: `./gradlew connectedGithubDebugAndroidTest`.
