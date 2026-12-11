<p align="center">
  <img src="docs/icon.png" width="112" alt="HTML Cleaner 应用图标">
</p>

<h1 align="center">HTML Cleaner</h1>

<p align="center">
  <b>通过 Google 富媒体搜索结果测试读取任意网页的完整 HTML，并保存为 TXT、PDF 或 Samsung Notes</b><br>
  完整 HTML · 本地预览 · TXT / PDF / SDOCX · 11 种语言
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
  <b>中文</b> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

HTML Cleaner 在应用内的 Google 富媒体搜索结果测试中打开网页，直接从该页面读取<b>完整</b>的渲染后 HTML（不经过剪贴板，并用 SHA-256 校验），在本地渲染，然后导出为纯文本、真正的文本 PDF 或 Samsung Notes 文件。不会删减任何内容：Google 提供的整个文档都会保留。

**下载：** APK 位于[发布页面](../../releases/latest)。需要 Android 10 或更高版本。

<p align="center">
  <img src="docs/screenshots/zh/1-language.png" width="150" alt="首次启动时选择语言">
  <img src="docs/screenshots/zh/2-import.png" width="150" alt="带进度和用时的导入页面">
  <img src="docs/screenshots/zh/3-export.png" width="150" alt="导出格式和 PDF 选项">
  <img src="docs/screenshots/zh/4-settings.png" width="150" alt="语言列表已收起的设置页面">
  <img src="docs/screenshots/zh/5-debug.png" width="150" alt="带时间选项的调试日志">
</p>

## 功能

- **自动模式**——填入网址、开始测试、打开“查看已测试的网页 → HTML”，并以经过校验的块（128–512 KiB）读取全部代码。
- **手动备选**——自行操作 Google 页面、从剪贴板获取 HTML、粘贴代码或打开 .html/.htm/.txt 文件；也可从浏览器分享网址。
- **本地预览**完整文档（默认关闭 JavaScript，在请求层面拦截广告和跟踪）。
- **导出**：按文档顺序的 TXT、带可选中文本的矢量 PDF（A4 纵向/横向/自动、页边距、缩放、页眉），以及真正的 Samsung Notes 文件（带图片的可编辑文本或页面图片）。
- **进度**显示百分比、已用时间和预计剩余时间——通知中也会显示。
- **后台工作**在前台服务中运行，带取消按钮；达到 Android 的 6 小时上限时会正常结束。
- **调试日志**（.txt）：安装后 24 小时内开启，之后每次启动后的第一分钟开启；时长可调，可持续记录或立即开启。绝不记录密码、Cookie 或令牌。
- **11 种语言**，首次启动时可选择语言；每个页面都有**重置**和**退出**按钮。

## 使用方法

1. 粘贴网址，或从浏览器分享到本应用。
2. 点按**自动处理**。如果 Google 要求同意或安全验证，请自行完成——之后应用会继续。
3. 预览会自动打开。
4. 选择**导出**，勾选 TXT、PDF 和/或 SDOCX，然后点按**开始导出**。

## 从源代码构建

需要 JDK 17+ 和 Android SDK 36。

```
./gradlew testGithubDebugUnitTest
./gradlew assembleGithubRelease   # app/build/outputs/apk/github/release/
```

如果存在 `signing/github-signing.properties`，发布版本将用它签名，否则使用本地调试密钥。

## 更多信息

[更新日志](CHANGELOG.md) · [已知限制](KNOWN_LIMITATIONS.md) · [第三方库](THIRD_PARTY_NOTICES.md)（英文）

## 许可证

Apache License 2.0——参见 [LICENSE](LICENSE)。

<sub>“Google”“Rich Results Test”和“Samsung Notes”是其各自所有者的商标。本项目与 Google 或三星无关。它只处理富媒体搜索结果测试向用户显示的 HTML，不会绕过验证码、登录或其他保护措施。</sub>
