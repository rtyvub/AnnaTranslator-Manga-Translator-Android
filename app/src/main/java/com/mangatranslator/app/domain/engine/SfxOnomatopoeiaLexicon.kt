package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.domain.model.OcrTextBlock

/**
 * Curated manga/manhwa sound-effect onomatopoeia lexicon and recognition sanitizer.
 * Supplies atmospheric contextual hints to AI models instead of brittle literal meanings,
 * and flags unrecognizable symbol noise gracefully.
 */
object SfxOnomatopoeiaLexicon {

    private data class SfxEntry(
        val pattern: String,
        val englishNuance: String
    )

    private val entries = listOf(
        // Impacts & Heavy Forces
        SfxEntry("ドゴ", "BOOM / KA-THOOM (heavy impact)"),
        SfxEntry("ドカーン", "KABOOM (explosion)"),
        SfxEntry("ドン", "BAM / THUD / DOOM (dramatic hit or presence)"),
        SfxEntry("バキ", "CRACK / CRUNCH (bone or hard break)"),
        SfxEntry("ボキ", "SNAP (bone/wood snapping)"),
        SfxEntry("ガン", "CLANG / SLAM (metallic or stunned shock)"),
        SfxEntry("ガツン", "WHAM / THWACK"),
        SfxEntry("バン", "BANG / SLAM (gunshot, door slam, or table slap)"),
        SfxEntry("ズドン", "THOOM / BLAM (heavy blast)"),
        SfxEntry("メキメキ", "CREAK-CRACK (building pressure or muscle/structure)"),
        SfxEntry("パリン", "SHATTER (glass breaking)"),
        // Movement, Speed & Wind
        SfxEntry("ザッ", "STEP / SWISH / DASH (sudden stop or brisk movement)"),
        SfxEntry("シュッ", "WHOOSH / ZIP (swift dodge or slice)"),
        SfxEntry("ビュン", "WHIZ (high-speed flying)"),
        SfxEntry("バサッ", "FLAP / RUSTLE (coat/wings opening)"),
        SfxEntry("ガタッ", "CLATTER (chair pushed back/sudden start)"),
        SfxEntry("ダッ", "DASH! (burst sprint)"),
        SfxEntry("ズザザ", "SKID (sliding friction stop)"),
        SfxEntry("ゴォ", "ROAR (rushing wind or flames)"),
        SfxEntry("ヒュウ", "WHOOSH (cold breeze / whistling wind)"),
        // Atmosphere, Emotion & Tension
        SfxEntry("ゴゴゴ", "MENACING / RUMBLE… (ominous aura)"),
        SfxEntry("シーン", "SILENCE… (dead quiet / awkward stillness)"),
        SfxEntry("ドキ", "THUMP / BA-DUMP (heartbeat: excitement or fear)"),
        SfxEntry("ドクン", "THUMP… (heavy heartbeat / realization)"),
        SfxEntry("バクバク", "POUNDING (racing heart)"),
        SfxEntry("ゾク", "SHIVER / CHILL (creepy dread or thrill)"),
        SfxEntry("ゾワ", "SHUDDER (goosebumps)"),
        SfxEntry("ピタ", "FREEZE / STOP (abrupt halt)"),
        SfxEntry("ハッ", "GASP (sudden realization)"),
        SfxEntry("ギク", "FLINCH (caught off guard)"),
        SfxEntry("ニヤ", "SMIRK / GRIN"),
        SfxEntry("ニコ", "SMILE (warm)"),
        SfxEntry("ジロ", "STARE / GLARE"),
        SfxEntry("ジー", "STARE… (fixed silent gaze)"),
        SfxEntry("ボソ", "MUTTER / MUMBLE"),
        SfxEntry("ザワザワ", "MURMUR / BUZZ (restless crowd)"),
        SfxEntry("クスクス", "GIGGLE / SNICKER"),
        SfxEntry("ビク", "STARTLE / JOLT"),
        SfxEntry("ポカン", "BLANK… (dumbfounded)"),
        SfxEntry("ワクワク", "THRILLED / EXCITED"),
        SfxEntry("ハラハラ", "NERVOUS / ON EDGE"),
        SfxEntry("イライラ", "IRRITATED / SEETHING"),
        SfxEntry("ムカ", "ANNOYED / SNAP"),
        SfxEntry("シュン", "GLOOMY / DEFLATED"),
        SfxEntry("ホッ", "SIGH OF RELIEF"),
        // Korean Manhwa Common Mimetics
        SfxEntry("두근", "BA-THUMP (heartbeat)"),
        SfxEntry("쿵", "THUD / BAM"),
        SfxEntry("짝", "SLAP / CLAP"),
        SfxEntry("휘익", "WHOOSH"),
        SfxEntry("번쩍", "FLASH"),
        SfxEntry("부들", "TREMBLE")
    )

    fun buildPromptHints(sfxBlocks: List<OcrTextBlock>): String {
        if (sfxBlocks.isEmpty()) return ""
        val matchedHints = mutableListOf<String>()
        for (block in sfxBlocks) {
            val normalized = normalizeKatakanaHiraganaForMatch(block.originalText)
            val match = entries.firstOrNull { normalized.contains(it.pattern) }
            if (match != null) {
                matchedHints += "${block.originalText}≈${match.englishNuance}"
            }
        }
        return if (matchedHints.isNotEmpty()) {
            "SFX_LEXICON_HINTS: ${matchedHints.distinct().take(12).joinToString("; ")}."
        } else ""
    }

    /**
     * Checks whether raw OCR output from an SFX region looks like real linguistic glyphs
     * rather than random ASCII/punctuation noise from halftone artwork (`||//_~`).
     */
    fun isPlausibleSfxText(raw: String): Boolean {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return false
        val meaningfulCount = cleaned.count { ch ->
            ch in '\u3040'..'\u30FF' || // Hiragana & Katakana
                ch in '\u4E00'..'\u9FFF' || // CJK Kanji/Hanzi
                ch in '\uAC00'..'\uD7AF' || // Hangul
                ch in '\u3130'..'\u318F' || // Hangul Jamo
                ch.isLetter()
        }
        return meaningfulCount >= 1 && meaningfulCount.toFloat() / cleaned.length >= 0.45f
    }

    internal fun normalizeKatakanaHiraganaForMatch(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            // Map small kana & prolonged vowels partially so "ドゴォォォン" still hits "ドゴ"
            when (ch) {
                'ー', '〜', '~', 'っ', 'ッ', 'ぁ', 'ァ', 'ぃ', 'ィ', 'ぅ', 'ゥ', 'ぇ', 'ェ', 'ぉ', 'ォ' -> continue
                in '\u3041'..'\u3096' -> sb.append((ch.code + 0x60).toChar()) // Convert Hiragana -> Katakana
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
