<p align="center">
  <img src="docs/icon.png" width="112" alt="HTML Cleaner ऐप आइकन">
</p>

<h1 align="center">HTML Cleaner</h1>

<p align="center">
  <b>Google के Rich Results Test से किसी भी वेब पेज का पूरा HTML पढ़ता है और उसे TXT, PDF या Samsung Notes के रूप में सहेजता है</b><br>
  पूरा HTML · स्थानीय पूर्वावलोकन · TXT / PDF / SDOCX · 11 भाषाएँ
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
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <b>हिन्दी</b>
</p>

---

HTML Cleaner ऐप के भीतर Google के Rich Results Test में वेब पेज खोलता है, उसी पेज से <b>पूरा</b> रेंडर किया गया HTML सीधे पढ़ता है – क्लिपबोर्ड के बिना, SHA-256 से जाँचा हुआ – उसे स्थानीय रूप से रेंडर करता है और सादे टेक्स्ट, असली टेक्स्ट वाले PDF या Samsung Notes फ़ाइल के रूप में निर्यात करता है। कुछ भी काटा नहीं जाता: Google जो पूरा दस्तावेज़ देता है, वह बना रहता है।

**डाउनलोड:** APK [रिलीज़ पेज](../../releases/latest) पर है। Android 10 या उसके बाद का संस्करण आवश्यक है।

<p align="center">
  <img src="docs/screenshots/hi/1-language.png" width="150" alt="पहली बार शुरू करने पर भाषा चुनना">
  <img src="docs/screenshots/hi/2-import.png" width="150" alt="प्रगति और अवधि के साथ आयात">
  <img src="docs/screenshots/hi/3-export.png" width="150" alt="निर्यात फ़ॉर्मैट और PDF विकल्प">
  <img src="docs/screenshots/hi/4-settings.png" width="150" alt="समेटी गई भाषा-सूची वाली सेटिंग्स">
  <img src="docs/screenshots/hi/5-debug.png" width="150" alt="समय विकल्पों वाला डीबग लॉग">
</p>

## सुविधाएँ

- **स्वचालित मोड** – URL डालता है, टेस्ट शुरू करता है, “टेस्ट किया गया पेज देखें → HTML” खोलता है और पूरा कोड जाँचे गए ब्लॉकों (128–512 KiB) में पढ़ता है।
- **मैनुअल विकल्प** – Google पेज खुद चलाएँ, क्लिपबोर्ड से HTML लें, कोड चिपकाएँ या .html/.htm/.txt फ़ाइल खोलें; ब्राउज़र से URL साझा करें।
- पूरे दस्तावेज़ का **स्थानीय पूर्वावलोकन** (JavaScript डिफ़ॉल्ट रूप से बंद, विज्ञापन और ट्रैकर अनुरोध स्तर पर अवरुद्ध)।
- **निर्यात**: दस्तावेज़ के क्रम में TXT, चुनने योग्य टेक्स्ट वाला वेक्टर PDF (A4 खड़ा/आड़ा/स्वचालित, हाशिये, स्केल, हेडर) और असली Samsung Notes फ़ाइलें (चित्रों सहित संपादन योग्य टेक्स्ट या पेज-चित्र)।
- **प्रगति** प्रतिशत, बीते समय और अनुमानित शेष समय के साथ – सूचना में भी।
- **पृष्ठभूमि में काम** रद्द करने के बटन वाली फ़ोरग्राउंड सेवा में; Android की 6 घंटे की सीमा पर सही ढंग से रुकता है।
- **डीबग लॉग** (.txt): स्थापना के बाद 24 घंटे, फिर हर शुरुआत के बाद पहला मिनट; अवधि बदली जा सकती है, स्थायी या तुरंत लॉगिंग। पासवर्ड, कुकीज़ या टोकन कभी नहीं।
- **11 भाषाएँ** और पहली शुरुआत पर भाषा चुनने का पेज; हर पेज पर **रीसेट** और **बंद करें**।

## उपयोग कैसे करें

1. URL चिपकाएँ या ब्राउज़र से ऐप में साझा करें।
2. **अपने-आप संसाधित करें** दबाएँ। अगर Google सहमति या सुरक्षा जाँच माँगे, तो उसे खुद पूरा करें – फिर ऐप आगे बढ़ता है।
3. पूर्वावलोकन अपने-आप खुलता है।
4. **निर्यात** चुनें, TXT, PDF और/या SDOCX चुनें और **निर्यात शुरू करें** दबाएँ।

## स्रोत कोड से बनाना

JDK 17+ और Android SDK 36 आवश्यक हैं।

```
./gradlew testGithubDebugUnitTest
./gradlew assembleGithubRelease   # app/build/outputs/apk/github/release/
```

अगर `signing/github-signing.properties` मौजूद है तो रिलीज़ बिल्ड उससे साइन होते हैं, वरना स्थानीय डीबग कुंजी से।

## अधिक जानकारी

[बदलाव](CHANGELOG.md) · [ज्ञात सीमाएँ](KNOWN_LIMITATIONS.md) · [तृतीय-पक्ष लाइब्रेरी](THIRD_PARTY_NOTICES.md) (अंग्रेज़ी में)

## लाइसेंस

Apache License 2.0 – देखें [LICENSE](LICENSE)।

<sub>“Google”, “Rich Results Test” और “Samsung Notes” अपने-अपने स्वामियों के ट्रेडमार्क हैं। यह प्रोजेक्ट Google या Samsung से जुड़ा नहीं है। यह केवल वही HTML संसाधित करता है जो Rich Results Test उपयोगकर्ता को दिखाता है और CAPTCHA, लॉगिन या अन्य सुरक्षा उपायों को दरकिनार नहीं करता।</sub>
