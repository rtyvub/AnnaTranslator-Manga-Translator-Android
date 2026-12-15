<div align="center">

<img src="docs/images/banner.jpg" alt="AnnaTranslator — Manga, Webtoon &amp; Manhua Translator for Android" width="100%" />

<br /><br />

<img src="docs/images/icon.png" alt="AnnaTranslator Icon" width="88" />

# AnnaTranslator

**Read &amp; translate Japanese manga, Korean webtoons, and Chinese manhua right on your Android phone.**  
No ads. No subscriptions. No tracking. Runs bubble detection offline and uses your own free AI API key.

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B-00C49A?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Version-v2.0.0-0066E6?style=for-the-badge" alt="Version v2.0.0" />
  <img src="https://img.shields.io/badge/Ads_%26_Trackers-Zero-10B981?style=for-the-badge" alt="Zero Ads" />
  <img src="https://img.shields.io/badge/License-Apache--2.0-334155?style=for-the-badge" alt="Apache-2.0 License" />
</p>

<p>
  <a href="https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android/releases/latest"><strong>📥 Download APK (Latest Release)</strong></a> &nbsp;·&nbsp;
  <a href="#-download--install-in-30-seconds"><strong>📖 30-Second Guide</strong></a> &nbsp;·&nbsp;
  <a href="#-auto-updates-with-obtainium"><strong>🔄 Obtainium</strong></a> &nbsp;·&nbsp;
  <a href="PRIVACY.md"><strong>🔒 Privacy Policy</strong></a>
</p>

</div>

---

## ⚡ How It Works

<div align="center">
  <img src="docs/images/how_it_works.jpg" alt="1. Open Any Comic — 2. Tap Translate — 3. Read Smoothly" width="100%" />
</div>

---

## 📥 Download & Install in 30 Seconds

Never installed an app from GitHub before? It only takes **3 easy steps**:

1. **Download the app file (`.apk`)**  
   Go to the **[Latest Release page](https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android/releases/latest)** and tap **`AnnaTranslator-v2.0.0.apk`**.  
   *(Only **one** APK file — it works on all Android 8.0+ phones, no guessing CPU versions!)*
2. **Install it on your phone**  
   Open the downloaded `.apk` file in your browser or Files app. If Android says *"For your security, your phone isn't allowed to install unknown apps"*, tap **Settings → Allow from this source**, then tap **Install**.
3. **Add your free Gemini API key**  
   Open **AnnaTranslator**, tap **Settings → Get API Key** (Google Gemini includes a free tier), paste your key once, and tap **Translate** on any page!

> [!TIP]
> Want to see how it works before setting up a key? Tap **Try Sample Manga** or **Try Sample Webtoon** right on the Home screen!

---

## 🔄 Auto-Updates with Obtainium

If you use **[Obtainium](https://github.com/ImranR98/Obtainium)** to keep Android apps updated automatically:

1. Open **Obtainium** → tap **Add App**.
2. Paste this repository URL (`https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android`).
3. Tap **Add** — whenever a new release drops, Obtainium notifies you and updates cleanly.

---

## ✨ Features

| Feature | What It Does For You |
| :--- | :--- |
| 🌐 **Built-In Browser + Ad Shield** | Browse webtoon &amp; comic sites directly in the app while blocking popups, redirect hijacks, trackers, and promo cards. |
| ⚡ **Offline Detection &amp; OCR** | Speech bubbles and Japanese / Korean / Chinese text are detected locally on your phone — no full comic pages uploaded to AI. |
| 🧠 **Story &amp; Character Memory** | Remembers character names, pronouns, and recent lines across chapters so dialogue stays natural and consistent. |
| 🇬🇧 **English &amp; Hindi Output** | Read in clean comic lettering (**English**) or natural / colloquial Devanagari (**Hindi**), with **Manga RTL**, **Webtoon Vertical**, and **Comic LTR** modes. |
| 📁 **Images, Clipboard, PDF &amp; CBZ** | Open gallery images, pasted screenshots, PDFs, or `.cbz` / `.zip` chapters — edit any bubble offline and export clean PNGs or translated PDFs. |
| 🎭 **Private &amp; Incognito Mode** | API keys stay encrypted locally with Android Keystore. Turn on **Incognito** to keep sessions out of Library &amp; history. |

---

## 🤖 Choose Your Translation Provider

You stay in full control of which AI key you use — **AnnaTranslator** never routes your key through any developer server:

| Provider | Best For | Free Tier? |
| :--- | :--- | :---: |
| **Google Gemini** *(Default)* | Fast manga &amp; webtoon chapters with natural nuance (`gemini-3.5-flash-lite` / `3.8-flash` / `4-hydrogen`) | Yes |
| **DeepSeek** | High-quality dialogue (`deepseek-chat` / `deepseek-reasoner`) | Pay-as-you-go |
| **DeepL** | Clean European / CJK translation (`:fx` free keys supported) | Yes |
| **Sarvam AI** | English → natural Indian language / Hindi workflows | Credit-based |
| **Self-Hosted PC GPU** | Optional Wi-Fi connection to your own PC running `manga-image-translator` (for LaMa neural inpainting) | Self-hosted |

---

<details>
<summary><strong>🛠️ For Developers &amp; Self-Builders (Click to expand architecture &amp; build instructions)</strong></summary>

<br />

### Split Mobile Pipeline
```text
[WebView / Gallery / PDF / CBZ / Share Sheet]
   ├─► 1. On-Device Detection  (ONNX Runtime + detector-v4-s_int8.onnx, Apache-2.0)
   ├─► 2. Reading Order Sort   (RTL manga bands / Vertical webtoon / LTR)
   ├─► 3. Offline CJK OCR      (Google ML Kit Text Recognition v2: JP / KR / ZH)
   ├─► 4. Text-Only Translation(Ordered JSON dialogue batch -> your chosen API key)
   └─► 5. Inpaint & Typeset    (Adaptive border flood + Canvas static-layout lettering)
```

### Build From Source
```bash
git clone https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android.git
cd AnnaTranslator-Manga-Translator-Android
./gradlew :app:testDebugUnitTest :app:assembleRelease
```
* To generate a signed release APK or AAB, create a local `keystore.properties` (ignored by Git) with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
* See [docs/SETUP_GUIDE.md](docs/SETUP_GUIDE.md) for PC GPU backend configuration and [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) for detailed technical notes and licenses.

</details>

---

<div align="center">
  Made for manga &amp; webtoon readers · Licensed under <a href="LICENSE">Apache-2.0</a> · <a href="PRIVACY.md">Privacy Policy</a>
</div>
