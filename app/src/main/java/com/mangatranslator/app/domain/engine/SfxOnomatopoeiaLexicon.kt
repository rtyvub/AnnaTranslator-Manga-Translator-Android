package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.TextType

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
        SfxEntry("ガッ", "CLACK / GRAB / SNAP (abrupt metallic or hand grip)"),
        SfxEntry("ガチャ", "CLACK / RATTLE (door handle or lock)"),
        SfxEntry("ガツン", "WHAM / THWACK"),
        SfxEntry("バン", "BANG / SLAM (gunshot, door slam, or table slap)"),
        SfxEntry("キヤ", "CREAK / SQUEAK (door or hinge turning)"),
        SfxEntry("キャ", "CREAK / SHRIEK"),
        SfxEntry("ギシ", "CREAK (wood or floorboard)"),
        SfxEntry("トッ", "STEP / HOP / TAP (light footstep)"),
        SfxEntry("パッ", "SNAP / FLASH (sudden opening or motion)"),
        SfxEntry("スッ", "SLIP / GLIDE (quiet swift motion)"),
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

    /**
     * Distinguishes floating narration/titles/credits/notes from true onomatopoeia SFX
     * and tiny breath/moan expressions so narration is inpainted and translated cleanly
     * instead of forced into non-destructive SFX pill captions.
     */
    fun classifyFreeTextType(rawText: String, boxAreaNorm: Int = 0): TextType {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return TextType.NARRATION

        val hasSentenceOrNotePunct = cleaned.any { it in SENTENCE_OR_NOTE_CHARS }
        val asciiLetters = cleaned.count { it in 'A'..'Z' || it in 'a'..'z' }
        val kanjiCount = cleaned.count { it in '\u4E00'..'\u9FFF' }
        val hiraganaCount = cleaned.count { it in '\u3040'..'\u309F' }
        val katakanaCount = cleaned.count { it in '\u30A0'..'\u30FF' }
        val hangulCount = cleaned.count { it in '\uAC00'..'\uD7AF' || it in '\u3130'..'\u318F' }
        val cjkTotal = kanjiCount + hiraganaCount + katakanaCount + hangulCount

        // Credits/badges in English or Kanji phrases, translator footnotes (※), or full sentences are narration/titles
        if (hasSentenceOrNotePunct || asciiLetters >= 3) {
            return TextType.NARRATION
        }
        if (kanjiCount >= 2 && (hiraganaCount >= 2 || cleaned.length >= 4 || katakanaCount == 0)) {
            return TextType.NARRATION
        }
        if (cjkTotal >= 8 && katakanaCount < cjkTotal / 2) {
            return TextType.NARRATION
        }

        // Tiny whispered breaths / gasps / moans (e.g., "はっ♥", "あんっ♥") belong to expressive dialogue puffs
        val hasHeartOrBreath = cleaned.any { it == '♥' || it == '♡' || it == '❤' }
        if (hasHeartOrBreath && hiraganaCount >= 1 && kanjiCount == 0 && cleaned.length <= 8) {
            return TextType.DIALOGUE
        }

        val normalized = normalizeKatakanaHiraganaForMatch(cleaned)
        val matchesKnownSfx = entries.any { normalized.contains(it.pattern) }
        val nonPunctCount = cleaned.count { !it.isWhitespace() && it !in SFX_IGNORE_PUNCT }
        val katakanaDominant = nonPunctCount in 1..12 && katakanaCount > 0 &&
            (katakanaCount.toFloat() / nonPunctCount) >= 0.65f && kanjiCount == 0
        val shortHangulMimetic = hangulCount in 1..4 && kanjiCount == 0 && hiraganaCount == 0 &&
            (matchesKnownSfx || boxAreaNorm >= 2400)

        return if (matchesKnownSfx || katakanaDominant || shortHangulMimetic) {
            TextType.SFX
        } else {
            TextType.NARRATION
        }
    }

    fun hasCjkScriptGlyph(raw: String): Boolean {
        return raw.any { ch ->
            ch in '\u3040'..'\u309F' ||
                ch in '\u30A0'..'\u30FF' ||
                ch in '\u4E00'..'\u9FFF' ||
                ch in '\uAC00'..'\uD7AF' ||
                ch in '\u3130'..'\u318F'
        }
    }

    private val SENTENCE_OR_NOTE_CHARS = charArrayOf(
        '。', '、', '※', '◆', '◇', '「', '」', '『', '』', '（', '）', '：', ':', '．'
    )
    private val SFX_IGNORE_PUNCT = charArrayOf('ー', '〜', '~', '！', '!', '？', '?', '…', '・', 'っ', 'ッ')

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
