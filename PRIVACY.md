# Privacy Policy — AnnaTranslator

**Last Updated:** December 2026

AnnaTranslator is designed with privacy first. We do **not** run developer-controlled analytics servers, ad networks, or user accounts.

## 1. What Runs Locally on Your Device
* **Bubble & Text Detection + CJK OCR:** Speech-bubble detection (`detector-v4-s_int8.onnx` via ONNX Runtime) and Japanese/Korean/Chinese text recognition (bundled offline Google ML Kit models) run locally on your Android device.
* **Translation History & Library:** Saved translated pages, edited regions, and reading settings are stored locally on your device.
* **API Keys:** Your translation API keys (Google Gemini, DeepSeek, DeepL, or Sarvam AI) are stored encrypted on your device using Android `EncryptedSharedPreferences` backed by the Android Keystore (`AES256-GCM`). Your keys are never shared with the app developer.

## 2. What Leaves Your Device (Only When You Trigger It)
* **AI Translation Requests:** In the default Split Mobile Pipeline, AnnaTranslator sends only the detected dialogue text lines (and optional context/glossary you configure) directly from your device over HTTPS to the AI provider you selected and configured with your own API key:
  * Google Gemini (`generativelanguage.googleapis.com`)
  * DeepSeek (`api.deepseek.com`)
  * DeepL (`api-free.deepl.com` / `api.deepl.com`)
  * Sarvam AI (`api.sarvam.ai`)
  Please review the privacy policy of whichever AI provider API key you choose to use.
* **Optional Self-Hosted PC Backend:** If you switch to Self-Hosted PC GPU mode, images are sent only to the local LAN or HTTPS endpoint address you specify.
* **In-App WebView Browsing & Optional Filter Updates:** Websites you open inside the built-in browser load directly in Android WebView with bundled ad/tracker blocking enabled. EasyList/EasyPrivacy filter list updates (`easylist.to`) only download if you explicitly tap Update in Settings.

## 3. Incognito Mode
When **Incognito Mode** is enabled inside AnnaTranslator, translated pages, library entries, WebView cache/history/cookies, and batch checkpoints are not written to persistent app storage (note that your chosen external AI API provider still receives the text needed to fulfill translation requests).

## 4. Zero Ads SDKs & Zero Tracking
AnnaTranslator contains **zero** third-party advertising SDKs, crash telemetry SDKs, or behavioral analytics trackers.

## 5. Contact
Questions or privacy requests can be opened via [GitHub Issues](https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android/issues).
