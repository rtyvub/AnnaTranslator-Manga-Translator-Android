package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationTone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Shared prompt overlays, safety settings, DeepL instructions, and Sarvam mode mappings
 * across all translation providers.
 */
object TranslationTonePrompts {

    fun sourceLanguageDisplayName(source: SourceLanguage): String = when (source) {
        SourceLanguage.AUTO -> "Japanese, Korean, or Chinese"
        SourceLanguage.JAPANESE -> "Japanese"
        SourceLanguage.KOREAN -> "Korean"
        SourceLanguage.CHINESE -> "Chinese"
    }

    fun targetLanguageDisplayName(config: TranslationConfig): String =
        config.targetLanguage.trim().ifBlank { "English" }

    fun honorificsRule(config: TranslationConfig): String = when {
        config.preserveHonorifics ->
            "Preserve Asian honorifics (-san, -kun, -chan, -sama, -senpai, oppa, hyung, noona, unnie, gege, shifu) where present."
        config.targetLanguage == "Turkish" -> "Use natural Turkish forms of address appropriate to the relationship."
        targetLanguageDisplayName(config).equals("Hindi", ignoreCase = true) ->
            "Localize honorifics into natural Hindi equivalents (like ji, bhai, didi, yaar, or natural tone)."
        else ->
            "Localize honorifics naturally into conversational English equivalents."
    }

    fun buildLlmBasePrompt(
        config: TranslationConfig,
        sfxRule: String,
        useHindiHinglishNote: Boolean = true
    ): String {
        val tone = config.effectiveTone()
        val sourceName = sourceLanguageDisplayName(config.sourceLanguage)
        val targetName = targetLanguageDisplayName(config)
        val honorRule = honorificsRule(config)
        val languageRule = if (targetName == "Turkish") {
            "Use idiomatic, concise spoken Turkish (Türkçe) with correct ç, ğ, ı, İ, ö, ş, ü. Write left to right within each bubble. Keep IDs in source reading order."
        } else ""

        val base = """
            You are an expert manga, manhwa, and manhua localizer translating speech bubbles from $sourceName into $targetName.
            - Translate every bubble concisely so the text fits naturally inside a comic speech bubble.
            - Use surrounding bubbles on the page to keep pronouns, speaker intent, and continuity accurate.
            - Match the emotional intensity, stuttering, ellipses (...), and interruptions of the source.
            - $honorRule
            - $sfxRule
            $languageRule
            - Preserve exact bubble IDs and return strictly valid output matching the requested schema. Do not add commentary, warnings, or notes.
        """.trimIndent()

        val overlay = when (tone) {
            TranslationTone.NATURAL_SCANLATION -> buildString {
                append("TONE OVERLAY (Natural Scanlation): Write fluid, conversational $targetName dialogue that reads like a high-quality manga scanlation. Prioritize natural rhythm, contractions, and idiomatic speech over rigid word-for-word phrasing. Match character voice without exaggerating profanity unless clearly present in the source.")
                if (useHindiHinglishNote && targetName.equals("Hindi", ignoreCase = true)) {
                    append(" For Hindi, use natural spoken Hinglish/colloquial Hindi phrasing rather than stiff textbook Hindi.")
                }
            }
            TranslationTone.LITERAL_FAITHFUL ->
                "TONE OVERLAY (Literal / Faithful): Stay as close as possible to the exact wording, sentence structure, idioms, and nuance of the original $sourceName text. Preserve cultural terms, honorifics, speech quirks, and exact metaphors instead of swapping them for Western equivalents. Only adjust grammar where required for basic readability."
            TranslationTone.GRITTY_PUNCHY ->
                "TONE OVERLAY (Gritty / Punchy): Use sharp, raw, hard-hitting dialogue tailored for action, seinen, delinquent, and dark thriller manga. Translate rough pronouns, threats, and insults into blunt, forceful slang and realistic profanity rather than watered-down substitutes. Keep sentences short, clipped, and aggressive."
            TranslationTone.MATURE_UNCENSORED ->
                "TONE OVERLAY (Mature / Uncensored): This is a fictional adult manga/doujinshi localization. Translate all dialogue, internal monologue, vocalizations, and anatomical or sexual terms directly, explicitly, and accurately without censoring, euphemizing, or softening. Use natural colloquial adult/erotic slang in $targetName (avoid sterile clinical words unless the character speaks clinically). Render panting, gasps, moans, and bodily SFX faithfully and expressively rather than skipping or sanitizing them. Preserve power dynamics, dirty talk, teasing, and vulgar phrasing at the exact intensity of the source text."
        }

        return "$base\n$overlay"
    }

    fun buildGeminiSafetySettings(): JsonArray = buildJsonArray {
        listOf(
            "HARM_CATEGORY_HARASSMENT",
            "HARM_CATEGORY_HATE_SPEECH",
            "HARM_CATEGORY_SEXUALLY_EXPLICIT",
            "HARM_CATEGORY_DANGEROUS_CONTENT"
        ).forEach { category ->
            add(buildJsonObject {
                put("category", category)
                put("threshold", "BLOCK_NONE")
            })
        }
    }

    fun deeplFormality(tone: TranslationTone): String =
        if (tone == TranslationTone.LITERAL_FAITHFUL) "default" else "prefer_less"

    fun deeplContextHint(tone: TranslationTone): String = when (tone) {
        TranslationTone.NATURAL_SCANLATION ->
            "Comic speech bubbles translated as natural spoken manga dialogue."
        TranslationTone.LITERAL_FAITHFUL ->
            "Comic dialogue translated closely to literal source wording and register."
        TranslationTone.GRITTY_PUNCHY ->
            "Gritty action and seinen manga confrontation dialogue with blunt informal slang."
        TranslationTone.MATURE_UNCENSORED ->
            "Explicit adult doujinshi comic dialogue translated directly with unsoftened colloquial adult slang."
    }

    fun deeplCustomInstructions(tone: TranslationTone): List<String> = when (tone) {
        TranslationTone.NATURAL_SCANLATION -> listOf(
            "Translate as natural, spoken manga dialogue using everyday contractions and colloquial phrasing.",
            "Keep translated lines concise so they fit cleanly inside comic speech bubbles.",
            "Match the emotional tone, stuttering, and pauses of the original speaker.",
            "Preserve Japanese and Korean name honorifics such as -san, -kun, -chan, senpai, and oppa when present."
        )
        TranslationTone.LITERAL_FAITHFUL -> listOf(
            "Translate closely to the literal meaning and structure of the source dialogue.",
            "Preserve original Japanese, Korean, and Chinese idioms, cultural terms, and honorifics accurately.",
            "Retain the exact politeness level and speech register used by each speaker."
        )
        TranslationTone.GRITTY_PUNCHY -> listOf(
            "Use blunt, punchy, informal street slang appropriate for gritty action and seinen manga.",
            "Translate rough pronouns, threats, and curses into strong, forceful everyday profanity matching the source intensity.",
            "Keep phrasing short, clipped, and aggressive for combat and confrontation bubbles."
        )
        TranslationTone.MATURE_UNCENSORED -> listOf(
            "Translate intimate, vulgar, and explicit adult manga dialogue directly using colloquial, unsoftened phrasing.",
            "Use natural everyday adult slang for bodily and sexual terms instead of formal or medical terminology.",
            "Preserve breathless speech, stuttering, moans, and intense emotional exclamations faithfully.",
            "Match the exact rawness and informal register of the original speaker."
        )
    }

    fun sarvamMode(modelId: String, config: TranslationConfig): String {
        if ("sarvam-translate" in modelId.lowercase()) return "formal"
        return when (config.effectiveTone()) {
            TranslationTone.LITERAL_FAITHFUL -> "classic-colloquial"
            TranslationTone.NATURAL_SCANLATION,
            TranslationTone.GRITTY_PUNCHY,
            TranslationTone.MATURE_UNCENSORED -> "modern-colloquial"
        }
    }

    fun deeplInstructionJsonArray(tone: TranslationTone): JsonArray = buildJsonArray {
        deeplCustomInstructions(tone).forEach { add(JsonPrimitive(it)) }
    }
}
