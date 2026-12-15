# User & Developer Setup Guide

## 1. Configuring Google Gemini / OpenAI (Split Mobile Pipeline)

In **Split Mobile Pipeline** mode, the app performs speech-bubble & text detection (`detector-v4-s_int8.onnx` INT8) and CJK character recognition (`ML Kit v2`) **locally on your Android device**, and sends only the tiny ordered JSON text list to your AI provider.

1. Open the **Settings** tab in the bottom navigation bar.
2. Select **Split Mobile Pipeline**.
3. Pick **Google Gemini** (has a free tier in supported regions) or **OpenAI**.
4. Tap **Get API Key** to open the official portal (`aistudio.google.com/app/apikey` or `platform.openai.com/api-keys`) in your browser.
5. Sign in, generate a key, copy it, and paste it into the **API Key** field. Your key is stored encrypted inside Android `EncryptedSharedPreferences` backed by the Android Keystore (`AES256-GCM`) and is only sent over TLS (`HTTPS`) directly to the chosen provider.
6. Tap **Test API Connection** to verify key validity and model access.
7. Choose your model preset:
   - `gemini-3.5-flash-lite`: Lowest latency (`thinkingLevel = minimal`), ideal for fast scrolling chapters.
   - `gemini-3.8-flash` *(default)*: Forced `thinkingLevel = low` for sharp scanlation nuance without 30–60s thinking delays.
   - `gemini-2.5-flash`: `thinkingBudget = 0`.
8. Optionally enable **18+ Mature / Uncensored**, **Preserve Honorifics**, **Translate SFX**, choose a **Genre Tone**, or add **Story Context** (character names / setting glossary), then tap **Save All Settings**.

---

## 2. Optional PC GPU Backend (`zyddnys/manga-image-translator`)

If you own an NVIDIA GPU PC and want heavy PyTorch models (`ctd` / `dbconvnext` + `48px` OCR + `LaMa` deep neural inpainting), you can offload translation over your home Wi-Fi without bundling GPL-3.0 code into the Android APK.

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

*(Note: verify your PC firewall allows inbound TCP port `5003` on your private home LAN.)*

### Step B: Connect Android to your PC

1. Find your PC's local Wi-Fi IPv4 address (e.g. `192.168.1.42`).
   - **Alternative over USB:** Run `adb reverse tcp:5003 tcp:5003` on your PC and enter `http://127.0.0.1:5003` in the app.
   - **Alternative over Internet:** Expose port `5003` over an encrypted HTTPS tunnel (Tailscale Serve / Cloudflare Tunnel / Caddy TLS). Unencrypted HTTP to public non-LAN domains is blocked by `LanSecurityInterceptor`.
2. In the app's **Settings** tab, switch **Processing Architecture** to **Self-Hosted PC GPU**.
3. Enter `http://192.168.1.42:5003` (replace with your PC IP).
4. Pick your server **Detector** (`ctd`, `default`, or `dbconvnext`), **Server Translator** (`sugoi`, `gemini`, `chatgpt`, `deepl`), and **Output Mode**:
   - **LaMa Patches + Editable UI** (`/translate/with-form/json`): Retrieves `manga-image-translator`'s LaMa-inpainted background patches and renders editable text in the app so you can fix lines or resize fonts locally.
   - **Direct Server PNG** (`/translate/with-form/image`): Displays the final PNG rendered directly by your PC server.
5. Tap **Test PC Backend Connection** to confirm OpenAPI endpoints are reachable, then tap **Save All Settings**.
