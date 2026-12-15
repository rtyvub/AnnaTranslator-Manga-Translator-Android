package com.mangatranslator.app.core

object AppConstants {
    const val JS_BRIDGE_NAME = "AndroidMangaBridge"
    const val PREFS_FILE = "secure_manga_translator_prefs"
    const val FILE_PROVIDER_AUTHORITY_SUFFIX = ".fileprovider"

    // Default model identifiers
    const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
    const val FAST_GEMINI_MODEL = "gemini-3.5-flash-lite"
    const val FLASH_GEMINI_MODEL = "gemini-3.8-flash"
    const val DEFAULT_DEEPSEEK_MODEL = "deepseek-chat"
    const val DEFAULT_DEEPL_MODEL = "deepl-next-gen"
    const val DEFAULT_SARVAM_MODEL = "mayura:v1"

    // Self-hosted manga-image-translator defaults
    const val DEFAULT_SELF_HOSTED_URL = "http://192.168.1.100:5003"

    // Official API Key portal URLs
    const val GEMINI_API_PORTAL = "https://aistudio.google.com/app/apikey"
    const val DEEPSEEK_API_PORTAL = "https://platform.deepseek.com/api_keys"
    const val DEEPL_API_PORTAL = "https://www.deepl.com/your-account/keys"
    const val SARVAM_API_PORTAL = "https://dashboard.sarvam.ai/"

    // ONNX Detector Asset
    const val ONNX_DETECTOR_ASSET_PATH = "models/detector-v4-s_int8.onnx"
}
