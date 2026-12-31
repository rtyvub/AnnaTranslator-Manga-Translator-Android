# User & Developer Setup Guide

## 1. Configuring Translation Providers (Split Mobile Pipeline)

In **Split Mobile Pipeline** mode, the app performs speech-bubble and text detection (`detector-v4-s_int8.onnx` INT8) and offline character recognition (**Google ML Kit Text Recognition v2 `16.0.1`** for **Japanese**, **Korean**, **Chinese**, and **English/Latin**) **locally on your Android device**, and sends only the ordered JSON text list (plus any glossary or story context you added) over HTTPS directly to your chosen provider. Gemini image fallback is **off by default** and requires explicit opt-in in **Settings -> Advanced**.

1. Open the **Settings** tab in the bottom navigation bar (calm drill-down overview with **TRANSLATION**, **READER**, and **MORE SETTINGS** cards).
2. Tap **Manage** on the top provider card (or open **Advanced -> Processing mode** to verify **On-device detection** is selected).
3. Choose one of the 4 supported providers:
   - **Google Gemini** *(Default, free tier available in supported regions)*
     - Portal: `https://aistudio.google.com/app/apikey`
     - Targets: all 7 selectable targets (`English`, `Hindi`, `Arabic`, `Indonesian`, `Japanese`, `Korean`, `Chinese`).
     - Models:
       - `gemini-3.5-flash-lite` *(default)*: Lowest latency (`thinkingLevel = minimal` in Fast Mode), ideal for fast scrolling chapters.
       - `gemini-3.8-flash`: Balanced speed and nuance (`thinkingLevel = low` in Fast Mode, avoiding 30-60s thinking delays).
       - `gemini-4-hydrogen`: Gemini 4 free-tier-friendly option (`thinkingLevel = low` in Fast Mode; you can also type `gemini-4-neon` if billing is enabled).
   - **DeepSeek** *(Pay-as-you-go)*
     - Portal: `https://platform.deepseek.com/api_keys`
     - Targets: all 7 selectable targets (`English`, `Hindi`, `Arabic`, `Indonesian`, `Japanese`, `Korean`, `Chinese`).
     - Models: `deepseek-flash` *(default)* and `deepseek-v4-pro` (both support optional thinking).
   - **DeepL API** *(Free tier available)*
     - Portal: `https://www.deepl.com/your-account/keys`
     - Targets: maps `EN-US`, `HI`, `AR`, `ID`, `JA`, `KO`, `ZH` (sources `JA`, `KO`, `ZH`, `EN`, or auto-detect).
     - Models: `deepl-next-gen` *(default, `prefer_quality_optimized`)* and `deepl-classic` (`latency_optimized`).
     - Free-tier keys ending with `:fx` automatically route to `api-free.deepl.com` (500,000 chars/month); Pro keys route to `api.deepl.com`.
   - **Sarvam AI (Mayura)** *(Credit-based / free tier, English to Indic specialist)*
     - Portal: `https://dashboard.sarvam.ai/`
     - Targets: **English** and **Hindi** only (English/Indic source text only; not Japanese, Korean, or Chinese source text, and not `Arabic`, `Indonesian`, `Japanese`, `Korean`, or `Chinese` targets).
     - Models: `mayura:v1` *(default)* and `sarvam-translate:v1`.
4. Tap **Get API Key** to open the selected provider's official portal in your browser.
5. Sign in, generate a key, copy it, and paste it into the **API Key** field. Your key is stored encrypted inside Android `EncryptedSharedPreferences` backed by the Android Keystore (`AES256-GCM`) and is sent only over TLS (`HTTPS`) directly to your chosen provider.
6. Tap **Test connection** to verify key validity and model access.
7. Pick **Source language** and **Translate to** separately:
   - **Source language** (printed comic language): `Auto (JP / KR / ZH / EN)`, `Japanese (Manga)`, `Korean (Manhwa / Webtoon)`, `Chinese (Manhua)`, or `English (Latin)`.
   - **Translate to** (7 selectable targets, including bidirectional `Japanese <-> Korean <-> Chinese` and `English`):
     - **English**: Clean comic lettering with optional all-caps mode.
     - **Hindi**: Natural Devanagari (`Natural / Standard` or `Colloquial / Slang` styles).
     - **Arabic** (`العربية`): Right-to-left bubble formatting using the bundled `Baloo Bhaijaan 2` font (SIL OFL 1.1).
     - **Indonesian** (`Bahasa Indonesia`): Clean comic lettering with optional all-caps mode.
     - **Japanese** (`日本語`), **Korean** (`한국어`), and **Chinese** (`中文`): Natural casing preserved automatically.
   - **Legacy Turkish notice:** **Turkish** has been removed from selectable targets. Existing Turkish translations in your Library stay readable and exportable, and if Turkish was previously saved you will be prompted to pick a supported target before translating.
8. Pick **Reading direction** based on the **original comic** (`Auto`, `Manga` right-to-left, `Webtoon` top-to-bottom, or `Comic` left-to-right), independent of target language text direction.
9. Customize optional settings inside the drill-down subpages (Settings auto-save changes):
   - **Translation style:** Tone (`Natural Scanlation`, `Literal / Faithful`, `Gritty / Punchy`, `Mature / Uncensored` with 1-line previews), font style, all-caps toggle, SFX mode, honorifics, story context, and glossary pairs.
   - **Appearance & scrolling:** Theme (`Light` / `System` / `Dark`), smart comic scrolling (`Off` / `Auto` / `Vertical` / `Horizontal`), and a read-only note for **Translate Ahead**.
   - **Browser privacy:** Ad blocking, strict popup protection, search engine (`Google` / `DuckDuckGo`), site exceptions allowlist, and manual EasyList / EasyPrivacy filter list updates.
   - **Advanced:** Processing mode (`On-device detection` vs `Self-hosted PC`), translation quality (`Fast` / `Quality` / `Advanced thinking`), hardware acceleration, local page cache, opt-in Gemini image fallback (off by default), detector confidence, emoji progress indicator, diagnostics, open-source licenses (including `Baloo Bhaijaan 2`), and Clear Library.

## 2. Reader Toolbar & Quick Settings

- **Pinned omnibar above fixed-size WebView:** The URL bar sits in a stacked header above the WebView so website fixed headers (such as `m.webtoons.com` and Pixiv) remain visible and tappable at high refresh rate without mid-scroll WebView resizing or jitter.
- **Floating reader toolbar (`Translate | Ahead | ⋯`):**
  - **Translate:** Translates the active page/chapter; tapping it again re-translates the current page in the same language.
  - **Ahead:** Off by default; opt in to queue up to 2 pages ahead using your API key.
  - **Language-version chips:** A scroll-aware row directly below `Translate | Ahead` switches between **Original** and saved target versions (replaces the old duplicate bottom toolbar).
  - **Overflow menu (`⋯`):** Holds `Page gallery`, `Save to Library` (only when auto-save is off and the page is unsaved), `Previous page` / `Next page` (PDF/CBZ), and `Hide toolbar`. `Edit bubbles`, `Save PNG`, and `Share` live in the **Library**.
- **Compact browser menu (`⋮` beside Reload):**
  - Top shortcut row: `Back`, `Forward`, `Home` (returns to Reader Home), and the icon-only **Translation settings** button (blue outlined gear with `文` badge).
  - Below the shortcuts: `Smart comic scrolling`, `Dark mode`, `Desktop site`, `Private mode` (asks before switching since it closes the current reader), and `Bookmarks` (opens saved sites). Address-bar bookmark and shield icons stay beside the URL.
- **Single `Translation settings` sheet:**
  - Shows the active provider/model name (e.g., `Gemini 3.5 Flash-Lite`), `Translate to`, `Translation tone` (with tone preview inside the picker), `Source language`, `Reading order`, and `Auto-save to Library` (shown as paused while Private mode is on while preserving your saved preference).
- **Private mode & WebView isolation:** Private mode skips new Library entries, bookmarks, and recovery checkpoints, disables Gemini image fallback, and uses an isolated WebView profile on devices supporting `MULTI_PROFILE` (see [PRIVACY.md](../PRIVACY.md)).

---

## 3. Optional PC GPU Backend (`zyddnys/manga-image-translator`)

If you own an NVIDIA GPU PC and want heavy PyTorch models (`ctd` / `dbconvnext` + `48px` OCR + `LaMa` deep neural inpainting), you can offload translation without bundling GPL-3.0 code into the Android APK. Self-Hosted PC GPU mode outputs **English**, **Japanese**, **Korean**, and **Chinese** only (`ENG`, `JPN`, `KOR`, `CHS`); use **Split Mobile Pipeline** for **Hindi**, **Arabic**, or **Indonesian**.

### Step A: Start `manga-image-translator` on your PC

Using Docker (recommended, CUDA GPU):
```bash
docker run --gpus all -p 5003:5003 zyddnys/manga-image-translator:latest \
  local -v --mode api --host 0.0.0.0 --port 5003 --use-gpu
```

Or from a Python clone of [zyddnys/manga-image-translator](https://github.com/zyddnys/manga-image-translator):
```bash
python -m manga_translator local -v --mode api --host 0.0.0.0 --port 5003 --use-gpu
```

### Step B: Connect Android to your PC

For security (`app/src/main/res/xml/network_security_config.xml`), **unencrypted HTTP is blocked globally** on Android, including raw LAN IP addresses (such as `http://192.168.1.42:5003`). Only `localhost`, `127.0.0.1`, `10.0.2.2` (Android emulator host), `*.local` mDNS hostnames, or **HTTPS** endpoints are permitted.

1. Choose a permitted connection method:
   - **USB (recommended):** Run `adb reverse tcp:5003 tcp:5003` on your PC and enter `http://127.0.0.1:5003` in the app.
   - **mDNS `.local` hostname on LAN:** If your PC and phone support mDNS, enter your `.local` address (for example, `http://my-pc.local:5003`) and allow inbound TCP port `5003` on your private network firewall.
   - **Encrypted HTTPS tunnel (LAN or Internet):** Expose port `5003` over HTTPS (for example, Tailscale Serve, Cloudflare Tunnel, or Caddy TLS) and enter your `https://...` URL.
2. In **Settings -> Advanced**, switch **Processing mode** to **Self-hosted PC**.
3. Enter your permitted backend URL (`http://127.0.0.1:5003`, `http://<host>.local:5003`, or `https://<your-tunnel>`).
4. Pick your server **Detector** (`ctd`, `default`, or `dbconvnext`), **Server Translator** (`sugoi`, `gemini`, `chatgpt`, `deepl`), and **Output Mode**:
   - **LaMa Patches + Editable UI** (`/translate/with-form/json`): Retrieves `manga-image-translator`'s LaMa-inpainted background patches and renders editable text in the app so you can fix lines or resize fonts locally.
   - **Direct Server PNG** (`/translate/with-form/image`): Displays the final PNG rendered directly by your PC server.
5. Tap **Test server** to confirm OpenAPI endpoints are reachable; settings save automatically.
