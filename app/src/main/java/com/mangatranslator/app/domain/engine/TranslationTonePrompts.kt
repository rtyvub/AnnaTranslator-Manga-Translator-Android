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
        SourceLanguage.AUTO -> "Japanese, Korean, Chinese, or English"
        SourceLanguage.JAPANESE -> "Japanese"
        SourceLanguage.KOREAN -> "Korean"
        SourceLanguage.CHINESE -> "Chinese"
        SourceLanguage.ENGLISH -> "English"
    }

    fun targetLanguageDisplayName(config: TranslationConfig): String =
        config.targetLanguage.trim().ifBlank { "English" }

    fun honorificsRule(config: TranslationConfig): String {
        val targetName = targetLanguageDisplayName(config)
        return when {
            config.preserveHonorifics -> when {
                targetName.equals("Japanese", ignoreCase = true) ->
                    "Preserve or naturally render honorifics (e.g. -さん/-君/-ちゃん/-様/-先輩, or original Korean/Chinese terms) where present."
                targetName.equals("Korean", ignoreCase = true) ->
                    "Preserve or naturally render honorifics (e.g. 오빠/형/누나/언니/씨/선배, or original terms) where present."
                targetName.equals("Chinese", ignoreCase = true) ->
                    "Preserve or naturally render honorifics (e.g. 哥/姐/前辈/师父, or original terms) where present."
                else ->
                    "Preserve Asian honorifics (-san, -kun, -chan, -sama, -senpai, oppa, hyung, noona, unnie, gege, shifu) where present."
            }
            targetName.equals("Arabic", ignoreCase = true) ->
                "Use natural Arabic forms of address."
            targetName.equals("Indonesian", ignoreCase = true) ->
                "Use natural Indonesian forms of address (such as kak, bang, mas, mbak, pak, bu, or casual pronouns) appropriate to the relationship."
            targetName.equals("Japanese", ignoreCase = true) ->
                "Use natural Japanese forms of address and speech register appropriate to the speaker relationship."
            targetName.equals("Korean", ignoreCase = true) ->
                "Use natural Korean forms of address and speech level (반말/존댓말) appropriate to the speaker relationship."
            targetName.equals("Chinese", ignoreCase = true) ->
                "Use natural Simplified Chinese forms of address appropriate to the speaker relationship."
            targetName.equals("Hindi", ignoreCase = true) ->
                "Localize honorifics into natural Hindi equivalents (like ji, bhai, didi, yaar, or natural tone)."
            else ->
                "Localize honorifics naturally into conversational English equivalents."
        }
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
        val languageRule = when {
            targetName.equals("Arabic", ignoreCase = true) ->
                "Write concise Modern Standard Arabic in logical right-to-left order. Keep bubble IDs and source page order."
            targetName.equals("Indonesian", ignoreCase = true) ->
                "Use natural spoken comic Indonesian (Bahasa Indonesia). Match casual pronouns (aku/kamu or gue/lo) to the speaker's tone, closeness, and grittiness rather than stiff textbook phrasing. Keep bubble IDs and source page order."
            targetName.equals("Japanese", ignoreCase = true) ->
                "Use natural, concise manga Japanese matching character voice, age, gender, and speech level (pronouns such as 俺/僕/私/あたし and appropriate sentence endings). Keep bubble IDs and source page order."
            targetName.equals("Korean", ignoreCase = true) ->
                "Use natural, concise manhwa Korean matching speaker relationship and speech level (반말/존댓말) with authentic spoken phrasing. Keep bubble IDs and source page order."
            targetName.equals("Chinese", ignoreCase = true) ->
                "Use natural, concise Simplified Chinese (简体中文) comic dialogue matching character voice and emotional tone. Keep bubble IDs and source page order."
            else -> ""
        }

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
                } else if (targetName.equals("Indonesian", ignoreCase = true)) {
                    append(" For Indonesian, use natural everyday spoken Bahasa Indonesia (aku/kamu, or gue/lo when fitting casual urban tone) instead of rigid formal prose.")
                } else if (targetName.equals("Japanese", ignoreCase = true)) {
                    append(" For Japanese, use crisp spoken manga lines with natural pronouns (俺/僕/私) and expressive endings.")
                } else if (targetName.equals("Korean", ignoreCase = true)) {
                    append(" For Korean, match 반말 and 존댓말 naturally to each speaker's relationship and emotion.")
                } else if (targetName.equals("Chinese", ignoreCase = true)) {
                    append(" For Chinese, use crisp spoken Simplified Chinese (简体中文) tailored to comic speech bubbles.")
                }
            }
            TranslationTone.LITERAL_FAITHFUL ->
                "TONE OVERLAY (Literal / Faithful): Stay as close as possible to the exact wording, sentence structure, idioms, and nuance of the original $sourceName text. Preserve cultural terms, honorifics, speech quirks, and exact metaphors instead of swapping them for Western equivalents. Only adjust grammar where required for basic readability."
            TranslationTone.GRITTY_PUNCHY -> buildString {
                append("TONE OVERLAY (Gritty / Punchy): Use sharp, raw, hard-hitting dialogue tailored for action, seinen, delinquent, and dark thriller manga. Translate rough pronouns, threats, and insults into blunt, forceful slang and realistic profanity rather than watered-down substitutes. Keep sentences short, clipped, and aggressive.")
                if (targetName.equals("Indonesian", ignoreCase = true)) {
                    append(" For Indonesian, prefer raw spoken pronouns (gue/lo) and sharp street slang when fitting.")
                } else if (targetName.equals("Japanese", ignoreCase = true)) {
                    append(" For Japanese, use blunt rough register (e.g. 俺/お前/てめえ) matching aggressive manga tone.")
                } else if (targetName.equals("Korean", ignoreCase = true)) {
                    append(" For Korean, use blunt, hard-hitting 반말 and rough colloquial phrasing matching the confrontation.")
                } else if (targetName.equals("Chinese", ignoreCase = true)) {
                    append(" For Chinese, use terse, punchy spoken Simplified Chinese slang matching aggressive tone.")
                }
            }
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
