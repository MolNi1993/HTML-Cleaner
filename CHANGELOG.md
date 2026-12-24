# Changelog

## 3.1

Corrections; settings, history and signing key stay the same.

- If Google refuses a test or asks for a sign-in, the app says so at once instead of waiting three
  minutes. After the sign-in, the test starts again by itself.
- "Try again" after an error message of Google loads the page again.
- The helper script can no longer reach the sign-in page when the page changes at that moment.
- Pages that use tables for their layout are exported completely: text and images from nested tables
  no longer get lost in TXT and Samsung Notes files, and headings, paragraphs and lists are kept.
- Words in table cells no longer run together; images inside tables are included.
- The page title is found even if it is outside `<head>`.
- Author names from the data of a page (JSON-LD) are decoded, for example `Zo\u00eb` → `Zoë`.
- Manual mode uses the address that was tested on Google's page.
- Images are loaded if their address contains spaces, square brackets, a single `%` or another
  address (`.../https://...`, as on web archives and image services).
- Images are found when a page keeps JSON instead of an address in its lazy-loading attributes.
- Images are requested again when a server asks for a pause (HTTP 429 and 503).
- The progress no longer jumps back while the HTML is being transferred.

## 3.0

First public version.

- Progress with percentage, elapsed time and estimated remaining time (screens and notification).
- Debug log with timing rules: 24 hours after the first installation, afterwards the first minute
  after each start; adjustable duration, permanent logging, instant activation.
- Interface in 11 languages with a language selection screen on first start (default: English).
- Background work with a cancel button in the notification and a clean stop at Android 15's
  6-hour limit for background data work.
- Reset and Exit buttons on every screen.
