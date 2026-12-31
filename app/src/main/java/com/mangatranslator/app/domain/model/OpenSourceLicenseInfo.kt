package com.mangatranslator.app.domain.model

data class OpenSourceLicenseEntry(
    val name: String,
    val license: String,
    val role: String,
    val url: String
)

object OpenSourceLicenses {
    val entries = listOf(
        OpenSourceLicenseEntry(
            name = "ogkalu/comic-text-and-bubble-detector (detector-v4-s_int8.onnx)",
            license = "Apache License 2.0",
            role = "On-device INT8 ONNX comic speech bubble & text region detector (MIT/Apache compatible replacement for GPL-3.0 comictextdetector)",
            url = "https://huggingface.co/ogkalu/comic-text-and-bubble-detector"
        ),
        OpenSourceLicenseEntry(
            name = "ONNX Runtime Mobile (com.microsoft.onnxruntime:onnxruntime-android)",
            license = "MIT License",
            role = "On-device quantized neural inference with XNNPACK / NNAPI acceleration",
            url = "https://github.com/microsoft/onnxruntime"
        ),
        OpenSourceLicenseEntry(
            name = "Google ML Kit Text Recognition v2 (Japanese / Korean / Chinese)",
            license = "Google APIs Terms of Service (bundled offline CJK models)",
            role = "On-device offline Japanese, Korean, and Chinese OCR",
            url = "https://developers.google.com/ml-kit/vision/text-recognition/v2"
        ),
        OpenSourceLicenseEntry(
            name = "zyddnys/manga-image-translator (Optional External Backend Protocol)",
            license = "GNU General Public License v3.0 (GPL-3.0)",
            role = "Supported only as a network-separated optional user-hosted server via FastAPI HTTP multipart protocol; zero GPL code is linked into this APK",
            url = "https://github.com/zyddnys/manga-image-translator"
        ),
        OpenSourceLicenseEntry(
            name = "Optional Community Filter Lists (External User Update)",
            license = "CC BY-SA 3.0 / GPL-3.0 (The EasyList Authors; downloaded only when user taps Update)",
            role = "Optional external ad/tracker filter subscriptions fetched directly to user device storage on request",
            url = "https://easylist.to/"
        ),
        OpenSourceLicenseEntry(
            name = "Baloo Bhaijaan 2 (res/font/baloo_bhaijaan_2.ttf)",
            license = "SIL Open Font License 1.1 (Copyright 2019 The Baloo 2 Project Authors; assets/BalooBhaijaan2-OFL.txt)",
            role = "Bundled variable Arabic typeface for comic dialogue and lettering",
            url = "https://github.com/EkType/Baloo2"
        ),
        OpenSourceLicenseEntry(
            name = "AndroidX, Jetpack Compose, Room, Security-Crypto, OkHttp, Coil, Kotlinx Serialization",
            license = "Apache License 2.0",
            role = "UI, local SQLite cache/history, Keystore AES encryption, networking, and JSON serialization",
            url = "https://source.android.com/"
        )
    )
}
