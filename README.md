<div align="center">

<img src="docs/images/banner.jpg" alt="AnnaTranslator: Manga, Webtoon &amp; Manhua Translator for Android" width="100%" />

<br /><br />

<img src="docs/images/icon.png" alt="AnnaTranslator Icon" width="88" />

# AnnaTranslator

**Read and translate Japanese manga, Korean webtoons, and Chinese manhua directly on Android.**  
No ads, no subscriptions, and no developer tracking. Bubble detection and CJK OCR run offline on your phone; just plug in your own free AI API key.

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B-00C49A?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <a href="https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android/releases/latest">
    <img src="https://img.shields.io/github/v/release/rtyvub/AnnaTranslator-Manga-Translator-Android?style=for-the-badge&color=0066E6&label=Release" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Ads-Zero-10B981?style=for-the-badge" alt="Zero Ads" />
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
  <img src="docs/images/how_it_works.jpg" alt="1. Open Any Comic, 2. Tap Translate, 3. Read Smoothly" width="100%" />
</div>

---

## 📥 Download & Install in 30 Seconds

Never installed an Android app from GitHub before? It only takes **3 quick steps**:

1. **Download the `.apk` file**  
   Open the **[Latest Release page](https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android/releases/latest)** and tap the **`.apk`** file under Assets.  
   *(One universal APK for all Android 8.0+ phones. Offline bubble detection and Japanese/Korean/Chinese OCR models are bundled inside, so there are no extra model downloads after installing.)*
2. **Install it on your phone**  
   Tap the downloaded file in Chrome or your Files app. If Android asks *"For your security, your phone isn't allowed to install unknown apps"*, tap **Settings → Allow from this source**, then hit **Install**.
3. **Add your free Gemini API key**  
   Open **AnnaTranslator**, tap **Settings → Get API Key** (Google Gemini includes a free tier), paste your key once, and tap **Translate** on any page.

> [!TIP]
> Want to test detection before adding an API key? Tap **Try Sample Manga** or **Try Sample Webtoon** right on the Home screen.

---

## 🔄 Auto-Updates with Obtainium

If you use **[Obtainium](https://github.com/ImranR98/Obtainium)** to keep your Android apps updated automatically:

1. Open **Obtainium** and tap **Add App**.
2. Paste `https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android`.
3. Tap **Add**. Obtainium will notify you whenever a new release is posted.

---

## ✨ What It Can Do

| Feature | How It Helps |
| :--- | :--- |
| 🌐 **Built-In Browser + Ad Shield** | Browse webtoon and comic sites inside the app while blocking popups, redirect hijacks, trackers, and promo banners. |
| ⚡ **Offline Bubble Detection & OCR** | Speech bubbles and Japanese, Korean, or Chinese text are detected locally on your phone, and the default mobile translation flow sends recognized text to your provider. Gemini image fallback requires opt-in. |
| 🧠 **Chapter & Character Memory** | Tracks recent dialogue lines, character names, and gender cues across chapters so translations stay consistent. |
| 🇬🇧 **English, Hindi & Turkish** | Read in clean comic lettering (**English**) or natural Devanagari (**Hindi**) or **Türkçe**, with **Manga RTL**, **Webtoon Vertical**, and **Comic LTR** modes. |
| 📁 **Images, Clipboard, PDF & CBZ** | Open gallery images, clipboard screenshots, PDFs, or `.cbz`/`.zip` files, fix any bubble in the offline editor, and export PNGs or PDFs. |
| 🎭 **Private & Incognito Mode** | API keys stay encrypted locally using Android Keystore. Turn on **Incognito** to keep reading out of your Library and history. |

---

## 🤖 Supported Translation Providers

You stay in full control of which API key you use. AnnaTranslator never routes your requests or keys through a middleman server:

| Provider | Best For | Free Tier? |
| :--- | :--- | :---: |
| **Google Gemini** *(Default)* | Fast manga and webtoon chapters with natural nuance (`gemini-3.5-flash-lite`, `3.8-flash`, `4-hydrogen`) | Yes |
| **DeepSeek** | High-quality dialogue (`deepseek-flash` / `deepseek-v4-pro`) | Pay-as-you-go |
| **DeepL** | Clean translation (`:fx` free keys supported) | Yes |
| **Sarvam AI** | English to natural Indian language / Hindi workflows | Credit-based |
| **Self-Hosted PC GPU** | Optional Wi-Fi link to your own PC running `manga-image-translator` with LaMa neural inpainting | Self-hosted |

---

<details>
<summary><strong>🛠️ For Developers &amp; Self-Builders (Click to expand architecture &amp; build steps)</strong></summary>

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

### Build & APK Verification
```bash
git clone https://github.com/rtyvub/AnnaTranslator-Manga-Translator-Android.git
cd AnnaTranslator-Manga-Translator-Android
./gradlew :app:testDebugUnitTest :app:assembleRelease
```
* Requires **Android SDK 36** to compile from source; run `./gradlew :app:assembleDebug` if building locally without a release `keystore.properties`.
* To sign release builds, create a local `keystore.properties` file (ignored by Git) with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
* **Official Release Signing SHA-256:** `58614e2e7cbba0c965995f95c65456ae4ffb4a088d25ccb1605a3f23c8170c5c`
* See [docs/SETUP_GUIDE.md](docs/SETUP_GUIDE.md) for PC GPU backend setup and [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) for architecture notes and open-source notices.

</details>

---

<div align="center">
  Built for manga &amp; webtoon readers · Licensed under <a href="LICENSE">Apache-2.0</a> · <a href="PRIVACY.md">Privacy Policy</a>
  <br />
  <sub>AnnaTranslator is a translation utility and does not host, store, or distribute any copyrighted comics.</sub>
</div>
