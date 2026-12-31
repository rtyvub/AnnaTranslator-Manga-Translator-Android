package com.mangatranslator.app.data.repository

import com.mangatranslator.app.domain.model.TranslationConfig
import java.security.MessageDigest

/** Scope reuse to the same chapter, translation context and output options. Never hash keys. */
internal fun translationSignature(
    config: TranslationConfig, source: String, group: String, page: Int, dialogue: List<String>, cast: String
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun appendField(value: Any) {
        val bytes = value.toString().toByteArray(Charsets.UTF_8)
        digest.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
        digest.update(':'.code.toByte())
        digest.update(bytes)
    }
    with(config) {
        listOf(provider, modelName, targetLanguage, translateSfx, sfxTranslationMode, isMatureUncensored,
            preserveHonorifics, genreTone, storyContextHint, processingMode, sourceLanguage, enableOnnxHardwareAccel,
            detectionConfidenceThreshold, multimodalFallbackWhenEmpty, selfHostedServerUrl, selfHostedDetector,
            selfHostedTranslator, selfHostedRenderMode, readingDirectionMode, qualityMode, thinkingDepth,
            glossaryEntries, hindiStyle, comicFontStyle, allCapsEnglish, source, group, page, cast).forEach(::appendField)
    }
    dialogue.forEach(::appendField)
    return "pipe_v4:${config.sourceLanguage.name}:${config.targetLanguage}:" + digest.digest().joinToString("") { "%02x".format(it) }
}
