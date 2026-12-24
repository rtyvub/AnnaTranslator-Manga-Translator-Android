# Privacy Policy (AnnaTranslator)

**Last Updated:** December 2026

AnnaTranslator is built to keep your reading private. There are no developer servers, analytics trackers, accounts, or ad networks inside the app.

## 1. What Stays on Your Phone
* **Bubble Detection & CJK OCR:** Speech bubble detection (`detector-v4-s_int8.onnx` via ONNX Runtime) and Japanese/Korean/Chinese text recognition (bundled offline Google ML Kit models) process images locally on your Android device. Comic images and recognized text are never sent to Google servers by ML Kit.
* **History & Library:** Saved translated pages, bubble edits, and reading settings are stored locally on your device.
* **API Keys:** Any API key you enter (Google Gemini, DeepSeek, DeepL, or Sarvam AI) is encrypted on your phone with Android `EncryptedSharedPreferences` backed by the Android Keystore (`AES256-GCM`). Keys are never sent to the app developer.

## 2. What Gets Sent Over the Network (Only When You Translate)
* **AI Translation Requests:** In the default Split Mobile Pipeline, AnnaTranslator sends only the detected text lines (plus any glossary or story context you added) over HTTPS directly to the AI provider whose API key you entered:
  * Google Gemini (`generativelanguage.googleapis.com`)
  * DeepSeek (`api.deepseek.com`)
  * DeepL (`api-free.deepl.com` / `api.deepl.com`)
  * Sarvam AI (`api.sarvam.ai`)
  Check the privacy policy of whichever AI provider API key you choose to use.
* **Optional Gemini image fallback:** If you opt in and local detection or OCR finds no text, AnnaTranslator may send a JPEG of the entire page to Gemini. This is off by default.
* **Optional Self-Hosted PC Mode:** If you enable Self-Hosted PC GPU mode, images are sent only to the local Wi-Fi or HTTPS address you enter.
* **Built-In Browser & Filter Lists:** Pages you visit load directly in Android WebView with bundled ad and tracker blocking turned on. EasyList/EasyPrivacy filter updates (`easylist.to`) are only downloaded if you tap Update in Settings.

## 3. Incognito Mode
Switching Incognito Mode closes the active reader. Incognito skips new Library entries, bookmarks and recovery checkpoints. It uses a separate WebView profile on supported devices. Isolated browser data and temporary documents or rendered pages can still reside on disk and are cleaned up on subsequent app starts. Files you explicitly export persist. Your chosen translation provider still receives the recognized text and translation context. Gemini image fallback is disabled in Incognito.

## 4. Zero Ads & Zero Developer Tracking
AnnaTranslator includes zero third-party advertising SDKs, crash telemetry SDKs, or developer analytics. As documented by Google for Android ML Kit Text Recognition (`com.google.mlkit:text-recognition-*`), Google's bundled ML Kit runtime automatically sends basic device and app performance diagnostics (encrypted in transit via HTTPS) for SDK health monitoring; no user images or recognized comic text are ever included.

## 5. Contact
If you have privacy questions, please open an issue on [GitHub Issues](https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android/issues).
