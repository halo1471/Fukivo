[**🇹🇷 Türkçe**](README.tr.md) | [**🇬🇧 English**](README.md)

# Fukivo

**Fukivo** is an Android reader for manga, manhwa and webtoons. It captures chapter pages from a website in a WebView, stores them locally, and translates speech bubbles on top of the original pages as a separate overlay. Original images are never modified.

## What is Fukivo?

Fukivo combines a local library, a WebView capture flow, on-device OCR/translation, and an optional PC acceleration bridge:

- Themes including **Ink & Paper** (`Mürekkep & Kâğıt`) and **Obsidian Studio** (`Obsidian Stüdyo`), plus light/dark and dynamic palette options.
- Capture chapter pages from a URL, organize them in folders, edit pages, and import/export chapters.
- Detect text, translate it with your preferred provider (OpenAI-compatible API, Gemini, or local LLM), and draw translations over the original image in a separate layer.
- Works offline for OCR and image cleanup; optional network services are configured by the user.
- **Mihon-compatible extensions:** Add your own extension repository URL (`index.pb` or `index.min.json`) from **Settings → Extension Store**. No repository is bundled by default.

## Highlights

- **On-device offline/hybrid engine**
  - `ogkalu` comic text and bubble detection.
  - `Baberu OCR v1.2` + `ML Kit` / `PaddleOCR`.
  - `LaMa Manga ONNX` background inpainting.
  - Original text color detection and `RTL` / `LTR` reading order.
  - **Performance / Battery Mode** that skips heavier ONNX OCR and LaMa work when selected.
- **Webtoon SmartStitch** — dominant-width stitching with zero split bubbles.
- **Koharu PC Bridge** — on your home Wi-Fi, use your PC GPU for a fast `detect → recognize → inpaint → translate` pipeline.
- **One-tap Detect + Translate** — run detection and translation in one action.
- **Pause / Resume / Cancel** — control long chapter jobs.
- **Series Glossary** — keep consistent names and terms across a series.
- **Hold to view original** — long-press to compare with the untouched page.
- **100% Turkish comic fonts** — bundled OFL fonts for natural Turkish typesetting.
- **Google Drive backup** and settings/chapter import and export.

## Privacy and safety

- Original page images are never overwritten, painted over, or recompressed; translations stay in a separate overlay layer.
- By default, only OCR text and required context are sent to translation services.
- Image sending is off by default. When explicitly enabled, only a cropped speech-bubble image is sent.
- API keys and user settings stay in DataStore; keys are not written into backup files.
- Plain `http://` is blocked on public translation endpoints; it is allowed only for localhost, RFC1918 private networks, emulators, and Tailscale/CGNAT addresses.

## Installation (Users)

1. Open the **Releases** page on GitHub and download `app-release.apk`.
   The APK is published only as a release asset, never committed to the repository.
2. Install the APK on your Android device (allow installation from the file manager/browser if asked).
3. First setup:
   - Open **Settings → AI Models** and download `Baberu OCR` (~122 MB) and `LaMa` (~197 MB).
   - Choose your translation engine (OpenAI-compatible API, Gemini, or local LLM) and enter the required settings.
   - Enable **Google Drive backup** and export/backup your settings before switching devices.
4. Optional — **Koharu PC Bridge**:
   1. Install and start Koharu on your PC.
   2. On the same Wi-Fi, run `pc_bridge/baslat.bat` (requires Python 3).
   3. In Fukivo **Settings → PC Bridge**, enable the bridge and enter your PC URL (plus the token if you set one).

> Installing a release build over an older debug-signed build requires uninstalling the old app. Back up your settings to Google Drive first.

## Build from Source (Developers)

Requirements:

- JDK 17 (JDK 17–21 supported; Gradle 8.9 does not run on JDK 25)
- Android SDK with `compileSdk` / `targetSdk` 35 (`minSdk` 26)
- Gradle wrapper (`gradlew` / `gradlew.bat`)

Debug build:

```powershell
.\gradlew.bat :app:assembleDebug
```

Tests and lint:

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
```

Release build:

1. Copy `keystore/release.properties.example` to `keystore/release.properties`.
2. Fill in your own keystore values. Never commit real passwords or `keystore/release.properties`.
3. Build:

```powershell
.\gradlew.bat :app:assembleRelease
```

`keystore/release.properties` and release keystores are gitignored. Without that file, the build warns and falls back to the debug signing key for local checks only.

## License & Third-Party Attributions

- Fukivo source code is licensed under the **Apache License 2.0** — see [LICENSE](LICENSE).
- Third-party components, adapted code, AI models, and fonts are listed in [NOTICE](NOTICE).
- **Mihon / Tachiyomi extension compatibility:** Fukivo adapts the Mihon source API and network layer for extension compatibility (Apache-2.0, see [NOTICE](NOTICE)). Fukivo is not an official Mihon fork and is not affiliated with Mihon or Tachiyomi.
- **AI models:** ogkalu comic bubble detector, PaddleOCR PP-OCR models, Baberu OCR, LaMa Manga ONNX, and Koharu-derived ideas are Apache-2.0 (see [NOTICE](NOTICE)).
- **Runtime libraries:** ONNX Runtime (MIT), OpenCV (Apache-2.0), Jsoup (MIT), OkHttp/Okio and AndroidX/Compose (Apache-2.0), ML Kit (Google APIs Terms of Service).
- **Fonts:** Patrick Hand, Comic Relief, Balsamiq Sans, and Itim are licensed under **SIL Open Font License 1.1**; license texts are in `app/src/main/assets/font/*_OFL.txt`.
