package com.freespeak.ime.text

import java.util.Locale

/**
 * Conservative, offline, zero-allocation-model disfluency post-processor that strips pure
 * non-lexical hesitation sounds (e.g. `uh`, `hmm`, `呃`, `嗯`, `えーと`, `äh`, `euh`) and collapses
 * stuttered word/phrase repetitions while prioritizing zero false deletions ("宁可漏删，不要误删").
 *
 * Designed to run *before* ITN (`NemoItnProcessor`) and OpenCC (`OpenCcConverter`) so fillers
 * between spoken numerals (e.g. "twenty, uh, five" or "两百，呃，五十") do not break normalization.
 */
object DisfluencyFilter {

    // Process-internal Unicode noncharacters (stripped from input on entry; impossible to collide).
    private const val GAP = '\uFDD0'
    private const val CAP_NEXT = '\uFDD1'

    // Languages where standalone "um" is a real lexical word (German "um 8 Uhr", Portuguese "um café", etc.).
    private val AMBIGUOUS_UM_LANGUAGES = setOf("de", "pt", "pl", "ro", "la")

    // Languages where standalone "er" is a real lexical word (German "er ist", Dutch "er is", Scandinavian "er").
    private val AMBIGUOUS_ER_LANGUAGES = setOf("de", "nl", "da", "nb", "no", "nn", "sv", "af")

    private val UNIVERSAL_LATIN_FILLER_REGEX = Regex(
        "^(?:uh+|uh+m+|um{2,}|erm+|hm{2,}|äh+|äh+m+|euh+|em{2,}|eh{2,}|э{2,}|эм+|хм{2,})$"
    )

    // Latin word tokens (including internal apostrophes/hyphens like "don't", "uh-oh", "twenty-five"),
    // deliberately excluding CJK scripts so mixed Chinese-English text tokenizes cleanly.
    private val NON_CJK_WORD_REGEX = Regex(
        "(?<![\\p{L}\\p{M}\\p{N}'’\\-\u2011./@#_])" +
            "[A-Za-z\\u00C0-\\u024F\\u0400-\\u04FF0-9]+" +
            "(?:['’\\-\u2011][A-Za-z\\u00C0-\\u024F\\u0400-\\u04FF0-9]+)*" +
            "(?![\\p{L}\\p{M}\\p{N}'’\\-\u2011/@#_])"
    )

    // Latin function/auxiliary/verb/number words after which ", uh/euh/äh/eh, " is mid-phrase rather than a true clause break.
    private val LATIN_UNFINISHED_BEFORE_COMMA = setOf(
        "i", "you", "we", "they", "he", "she", "it",
        "a", "an", "the", "this", "that", "these", "those",
        "my", "your", "our", "their", "his", "her", "its",
        "to", "of", "in", "on", "at", "for", "with", "from", "by", "about", "into", "as", "than",
        "and", "but", "or", "so", "because", "if", "when", "while", "although", "though", "since", "until", "unless",
        "who", "whom", "whose", "which", "what", "where", "how",
        "is", "am", "are", "was", "were", "be", "been", "being",
        "have", "has", "had", "do", "does", "did",
        "can", "could", "will", "would", "shall", "should", "may", "might", "must",
        "i'm", "you're", "we're", "they're", "he's", "she's", "it's", "that's", "there's",
        "i've", "we've", "they've", "i'll", "we'll", "i'd", "we'd",
        "don't", "doesn't", "didn't", "can't", "couldn't", "won't", "wouldn't", "shouldn't", "isn't", "aren't", "wasn't", "weren't",
        "want", "wanted", "wants", "need", "needed", "needs", "think", "thought", "thinks",
        "know", "knew", "knows", "feel", "felt", "feels", "like", "liked", "likes",
        "say", "says", "said", "go", "goes", "going", "went", "get", "gets", "getting", "got",
        "make", "makes", "making", "made", "take", "takes", "taking", "took", "see", "sees", "saw",
        "give", "gives", "gave", "tell", "tells", "told", "ask", "asks", "asked",
        "buy", "buys", "bought", "use", "uses", "used", "try", "tries", "tried",
        "cost", "costs", "mean", "means", "meant", "keep", "keeps", "kept", "let", "lets",
        "just", "really", "very", "quite", "pretty", "also", "still", "even",
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
        "hundred", "thousand", "million", "billion",
        // French / Spanish / German mid-phrase connectors & unfinished verbs (excluding V2 post-verbal pronouns like German "komme ich, ...")
        "que", "qui", "de", "du", "des", "à", "au", "aux", "et", "ou", "mais", "pour", "dans", "sur", "avec", "sans",
        "je", "tu", "il", "elle", "ils", "elles", "le", "la", "les", "un", "une", "ce", "cette", "ces",
        "est", "sont", "suis", "veux", "peux", "dois", "pense", "crois",
        "und", "oder", "dass", "für", "mit", "von", "zu", "bei", "nach",
        "ein", "eine", "einen", "einem", "einer",
        "yo", "tú", "él", "ella", "y", "e", "o", "u", "pero", "porque", "como", "con", "por", "para", "sin", "del", "al",
        "el", "los", "las", "una", "es", "son", "estoy", "está", "quiero", "puedo", "creo", "pienso",
    )

    // Words that can legitimately appear twice in a row in grammar or natural emphatic speech.
    private val PROTECTED_DOUBLE_WORDS = setOf(
        // Grammar double words (en, de, fr)
        "that", "had",
        "die", "das", "der", "sie",
        "nous", "vous", "faire",
        // Emphatic / conversational / onomatopoeic reduplications (en, de, fr, es, pt)
        "very", "really", "so", "too", "many", "much", "long", "far", "quite", "way",
        "yes", "yeah", "yep", "yup", "no", "nope", "nah",
        "ok", "okay", "sure", "right", "well", "now", "there", "here",
        "bye", "goodbye", "ciao", "hi", "hey", "hello", "yo",
        "please", "wait", "stop", "go", "come", "look", "listen", "hush", "shh",
        "don't", "never", "ever", "more", "again", "slowly", "careful", "easy",
        "ha", "haha", "hehe", "hoho", "oh", "ooh", "ah", "aw", "aww", "ow", "ouch", "wow", "whoa", "woo", "yay", "boo",
        "blah", "la", "na", "da", "yum", "nom", "my", "dear", "good", "night", "knock", "beep", "ring", "tick", "chop", "tut", "tsk", "fifty", "win",
        "ja", "nein", "doch", "sehr", "ganz", "viel", "weit", "lange", "bitte", "warte", "komm", "los", "hallo", "tschüss", "ach",
        "oui", "non", "si", "très", "bien", "vite", "allô", "salut", "coucou", "bravo", "merci", "bon", "là",
        "sí", "não", "muy", "muito", "más", "mais", "ya", "já", "bem", "casi", "quase",
        "hola", "olá", "adiós", "tchau", "chau", "vale", "bueno", "bom", "vamos", "mira", "oye", "espera", "je",
    )

    private val PROTECTED_REPEATED_PHRASES = setOf(
        "thank you", "thanks a lot", "of course", "all right", "hold on", "hang on", "come on",
        "let's go", "good job", "well done", "good morning", "good night", "my god", "oh boy",
        "i know", "i see", "no way", "not bad", "for sure", "me too", "you too", "watch out",
    )

    private val ALLOWED_SINGLE_LETTER_REPEATS = setOf("i", "a", "à", "y", "e", "o", "u")

    private val CJK_AFFIRMATIVES_KEEP_COMMA = setOf(
        "好", "好的", "好吧", "好呀", "好啊", "好嘞",
        "是", "是的", "是啊", "对", "对的", "对啊", "對", "對的", "對啊",
        "行", "行吧", "可以", "没问题", "沒問題", "当然", "當然", "没错", "沒錯",
        "喂", "哎", "哦", "噢", "啊", "嗯",
        "はい", "ええ", "うん", "いいえ", "なるほど", "たしかに",
    )

    private val CJK_UNFINISHED_SUFFIXES = listOf(
        "觉得", "覺得", "认为", "認為", "希望", "准备", "準備", "打算", "开始", "開始", "继续", "繼續",
        "可以", "需要", "应该", "應該", "可能", "大概", "或者", "还是", "還是", "如果", "因为", "因為", "所以", "虽然", "雖然", "但是", "而且",
        "我们", "我們", "你们", "你們", "他们", "他們", "她们", "她們", "这个", "這個", "那个", "那個", "分之",
        "的", "地", "得", "是", "在", "有", "把", "被", "给", "給", "从", "從", "向", "往", "对", "對", "跟", "和", "与", "與",
        "要", "想", "会", "會", "能", "我", "你", "您", "他", "她", "它", "这", "這", "那",
        // Japanese topic & case particles
        "は", "が", "を", "に", "で", "と", "の", "も", "へ",
    )

    // 1-char Mandarin/Cantonese function/pronoun words that cannot be standalone predicate answers before continuation.
    private val CJK_SAFE_SINGLE_STUTTER_CHARS = setOf(
        '我', '你', '您', '他', '她', '它', '祂',
        '这', '這', '那',
        '把', '被', '从', '從', '向', '往', '因', '如', '若', '但', '而',
    )

    // Conversational CJK phrases that are commonly repeated intentionally with a comma.
    private val CJK_PROTECTED_REPEAT_PHRASES = setOf(
        "好的", "好吧", "好呀", "好啊", "好嘞", "得嘞",
        "是的", "是啊", "对的", "对啊", "对呀", "對的", "對啊", "對呀",
        "可以", "行吧", "行的", "没错", "沒錯", "没问题", "沒問題", "当然", "當然",
        "明白", "收到", "了解", "知道", "知道了",
        "谢谢", "謝謝", "多谢", "多謝", "感谢", "感謝", "不客气", "不客氣",
        "没事", "沒事", "没事儿", "沒事兒", "没关系", "沒關係", "不要紧", "不要緊",
        "不好意思", "对不起", "對不起", "抱歉",
        "再见", "再見", "拜拜", "晚安", "早安", "你好", "您好", "哈喽", "欢迎", "歡迎", "恭喜", "加油",
        "小心", "注意", "慢点", "慢點", "快点", "快點", "等等", "等一下", "稍等", "算了", "罢了", "罷了", "别急", "別急",
        "不要", "不用", "不必", "不是", "没有", "沒有", "不对", "不對", "不行", "不可以", "不能", "不会", "不會", "不知道",
        "来吧", "來吧", "走吧", "去吧", "吃吧", "看吧",
        "嗯嗯", "哈哈", "呵呵", "嘿嘿", "嘻嘻", "呜呜", "嗚嗚", "哎呀", "哎哟", "哎喲", "天哪", "天啊", "我的天", "真的", "真的吗", "真的嗎",
        // Japanese conversational / adverbial repeats
        "はい", "ええ", "うん", "いいえ", "いや", "そう", "まあ", "よし", "ほら", "ねえ", "おい", "もし", "ただ", "まだ", "もう", "すぐ",
        "ありがとう", "すみません", "ごめん", "お願い", "だめ", "ダメ", "無理", "本当", "ほんと", "なるほど", "たしかに", "もちろん",
    )

    private val CJK_NUMERAL_CHARS = setOf(
        '零', '〇', '一', '二', '三', '四', '五', '六', '七', '八', '九', '十',
        '百', '千', '万', '萬', '亿', '億', '两', '兩',
        '壹', '贰', '貳', '叁', '參', '肆', '伍', '陆', '陸', '柒', '捌', '玖', '拾', '佰', '仟',
        '点', '點',
    )

    private val CJK_LAUGH_CHARS = setOf(
        '哈', '呵', '嘿', '嘻', '呜', '嗚', '哇', '啦', '啪', '咚', '嘟', '叮',
        '喵', '汪', '咩', '呱', '嗡', '轰', '轟', '哗', '嘩', '哒', '噠', '突',
        '呼', '咻', '嗖', '啧', '嘖', '哟', '喲', '哎', '喂', '哦', '噢', '啊', '嗯',
        '略', '咕', '吱', '沙', '隆', '砰', '嘭', '咔', '嚓', '唰',
    )

    // Characters commonly spoken 3+ times as standalone emphatic clauses ("对对对，...", "好好好！", "不不不，...", "买买买！").
    private val CJK_STANDALONE_EMPHATIC_CHARS = setOf(
        '好', '对', '對', '是', '行', '不', '别', '別', '来', '來', '走', '快',
        '买', '買', '冲', '沖', '牛', '棒', '赞', '讚', '妙', '等', '干', '幹',
        '上', '退', '撤', '跑', '要', '去', '给', '給', '有', '让', '讓',
        '看', '听', '聽', '说', '說', '吃', '喝', '滚', '滾', '停', '慢', '稳', '穩',
        '高', '强', '強', '真', '帅', '帥', '美', '香', '爽', '痛', '疼', '惨', '慘', '错', '錯', '难', '難', '贵', '貴',
    )

    // Characters whose legitimate AA reduplication can precede an identical morpheme ("谢谢谢老师", "天天天蓝", "哥哥哥俩").
    private val CJK_LEXICAL_AA_OVERLAP_CHARS = setOf(
        '谢', '謝', '天', '哥', '姐', '弟', '妹', '爸', '妈', '媽', '爷', '爺', '奶', '叔', '婶', '嬸', '舅', '姑', '姨', '星', '宝', '寶',
    )

    private val PAUSE_PUNCT = setOf(',', '，', '、', '—', '–')
    private val SENTENCE_END_PUNCT = setOf('.', '。', '!', '！', '?', '？', ';', '；', '\n', '\r')
    private val CLAUSE_BOUNDARY_PUNCT = PAUSE_PUNCT + SENTENCE_END_PUNCT + setOf(':', '：', '…')
    private val OPEN_QUOTES = setOf('"', '\'', '“', '‘', '「', '『', '«', '‹')
    private val CLOSE_QUOTES = setOf('"', '\'', '”', '’', '」', '』', '»', '›')

    // Clause-initial unpunctuated 2x pronoun/demonstrative stutter: e.g. "我我想" -> "我想", "这这个" -> "这个"
    private val CJK_CLAUSE_START_PRONOUN_STUTTER = Regex(
        "(?<=^|[，,、。！？.!?;；:：\\n$GAP$CAP_NEXT\\s])" +
            "(我{2,}|你{2,}|您{2,}|他{2,}|她{2,}|它{2,}|这{2,}|這{2,})" +
            "(?=[\\p{IsHan}])"
    )

    fun clean(
        text: String,
        language: String? = null,
        preferredLanguages: Set<String> = emptySet(),
    ): String {
        if (text.isBlank() || text.length > 8192) return text

        val sanitized = if (GAP in text || CAP_NEXT in text) {
            text.filter { it != GAP && it != CAP_NEXT }
        } else {
            text
        }
        if (sanitized.isBlank()) return text

        val lang = language
            ?.lowercase(Locale.ROOT)
            ?.substringBefore('-')
            ?.substringBefore('_')
            ?.takeUnless { it.isBlank() || it == "auto" || it == "same" }

        val prefs = preferredLanguages
            .map { it.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_') }
            .filter { it.isNotBlank() }
            .toSet()

        val allowEnglishUm = lang == "en" ||
            (lang !in AMBIGUOUS_UM_LANGUAGES && "en" in prefs && prefs.none { it in AMBIGUOUS_UM_LANGUAGES })
        val allowEnglishEr = lang == "en" ||
            (lang == null && "en" in prefs && prefs.none { it in AMBIGUOUS_ER_LANGUAGES })
        val allowSpanishEh = lang == "es"

        var working = sanitized
        var modified = false

        // Stage 1: Remove pure hesitation fillers (bounded loop handles long utterances with many fillers).
        var passes = 0
        while (passes++ < 64) {
            val afterLatin = removeLatinFillers(working, allowEnglishUm, allowEnglishEr, allowSpanishEh)
            val afterCjk = removeCjkFillers(afterLatin)
            if (afterCjk == working) break
            working = afterCjk
            modified = true
        }

        // Stage 2: Collapse stuttered word and phrase repetitions.
        val afterSpacedStutter = collapseSpacedRepetitions(working)
        if (afterSpacedStutter != working) {
            working = afterSpacedStutter
            modified = true
        }

        val afterCjkStutter = collapseCjkRepetitions(working)
        if (afterCjkStutter != working) {
            working = afterCjkStutter
            modified = true
        }

        // Strict identity guarantee: never alter formatting of clean text when nothing matched.
        if (!modified) return text

        val finalized = finalizeText(working)

        // Whole-utterance guard: if cleaning leaves no letters or digits (e.g. standalone "Hmm." or "嗯"),
        // keep the original transcription untouched.
        if (finalized.none { it.isLetterOrDigit() }) return text

        return finalized
    }

    // -------------------------------------------------------------------------
    // Stage 1A: Latin / Cyrillic Hesitation Fillers
    // -------------------------------------------------------------------------

    private fun removeLatinFillers(
        input: String,
        allowEnglishUm: Boolean,
        allowEnglishEr: Boolean,
        allowSpanishEh: Boolean,
    ): String {
        val matches = NON_CJK_WORD_REGEX.findAll(input).toList()
        if (matches.isEmpty()) return input

        for (m in matches) {
            val word = m.value
            // Protect acronyms (e.g. "ER", "UH", "UM", "HM") and hyphenated/apostrophe compounds ("uh-oh", "uh-huh").
            if (word.any { it == '-' || it == '\u2011' || it == '\'' || it == '’' || it.isDigit() }) continue
            if (word.length >= 2 && word.all { it.isUpperCase() }) continue
            // Protect domain/file extensions like "um.com"
            val afterWordIdx = m.range.last + 1
            if (afterWordIdx < input.length && input[afterWordIdx] == '.' &&
                afterWordIdx + 1 < input.length && input[afterWordIdx + 1].isLetterOrDigit()
            ) continue

            if (isEnclosedInQuotes(input, m.range.first, afterWordIdx)) continue
            if (isFollowedByQuestionOrExclamation(input, afterWordIdx)) continue

            val lower = word.lowercase(Locale.ROOT)
            val followedByPause = isImmediatelyFollowedByPauseOrEllipsis(input, afterWordIdx)
            val atClauseStart = isAtClauseStart(input, m.range.first)

            val isFiller = when {
                UNIVERSAL_LATIN_FILLER_REGEX.matches(lower) -> true
                lower == "hm" -> atClauseStart || followedByPause
                lower == "um" -> allowEnglishUm
                lower == "er" -> allowEnglishEr && (word[0].isLowerCase() || followedByPause)
                lower == "eh" -> allowSpanishEh && followedByPause
                else -> false
            }
            if (!isFiller) continue

            // Perform surgical removal of this single match and return so outer loop re-evaluates cleanly.
            val capitalizeNext = word[0].isUpperCase() && isAtSentenceStart(input, m.range.first)
            return exciseFillerSpan(input, m.range.first, afterWordIdx, capitalizeNext)
        }
        return input
    }

    // -------------------------------------------------------------------------
    // Stage 1B & 1C: Chinese & Japanese Hesitation Fillers
    // -------------------------------------------------------------------------

    private fun removeCjkFillers(input: String): String {
        val hasCjk = input.any { isCjkChar(it) }
        if (!hasCjk) return input

        val len = input.length
        var i = 0
        while (i < len) {
            val ch = input[i]

            // 1. Mandarin / Cantonese "呃+"
            if (ch == '呃') {
                var end = i + 1
                while (end < len && input[end] == '呃') end++
                val prevChar = prevNonMarkerChar(input, i)
                val nextChar = nextNonMarkerChar(input, end)
                val isMedicalWord = prevChar == '打' || prevChar == '嗳' || prevChar == '噯' || nextChar == '逆'
                if (!isMedicalWord &&
                    !isEnclosedInQuotes(input, i, end) &&
                    !isFollowedByQuestionOrExclamation(input, end)
                ) {
                    return exciseFillerSpan(input, i, end, capitalizeNext = false)
                }
                i = end
                continue
            }

            // 2. Simplified homophone "额+" ONLY when isolated by clause boundary on left AND pause/ellipsis on right
            if (ch == '额') {
                var end = i + 1
                while (end < len && input[end] == '额') end++
                if (isAtClauseStart(input, i) &&
                    isImmediatelyFollowedByPauseOrEllipsis(input, end) &&
                    !isEnclosedInQuotes(input, i, end) &&
                    !isFollowedByQuestionOrExclamation(input, end)
                ) {
                    return exciseFillerSpan(input, i, end, capitalizeNext = false)
                }
                i = end
                continue
            }

            // 3. Mandarin "嗯+": NEVER remove standalone or normal sentence-initial affirmative "嗯，好的".
            //    Remove ONLY when:
            //    (a) Mid-sentence parenthetical ", 嗯," / "，嗯……", OR
            //    (b) Immediately preceded by GAP (part of a chained filler like "呃，嗯，我想...").
            if (ch == '嗯') {
                var end = i + 1
                while (end < len && input[end] == '嗯') end++
                val precededByMidSentencePause = isPrecededByMidSentencePause(input, i)
                val precededByGap = hasImmediateGapBefore(input, i)
                if ((precededByMidSentencePause || precededByGap) &&
                    isImmediatelyFollowedByPauseOrEllipsis(input, end) &&
                    !isEnclosedInQuotes(input, i, end) &&
                    !isFollowedByQuestionOrExclamation(input, end)
                ) {
                    return exciseFillerSpan(input, i, end, capitalizeNext = false)
                }
                i = end
                continue
            }

            // 4. Japanese Hiragana fillers at clause boundary
            if (ch in '\u3040'..'\u309F' && isAtClauseStart(input, i)) {
                val jaEnd = matchJapaneseFillerAt(input, i)
                if (jaEnd > i &&
                    !isEnclosedInQuotes(input, i, jaEnd) &&
                    !isFollowedByQuestionOrExclamation(input, jaEnd)
                ) {
                    return exciseFillerSpan(input, i, jaEnd, capitalizeNext = false)
                }
            }

            i++
        }
        return input
    }

    private fun matchJapaneseFillerAt(input: String, start: Int): Int {
        val rem = input.substring(start)
        // Prolonged forms ("えーと", "えーっと", "あのー") do not occur at the start of lexical Japanese words.
        Regex("^(?:えー+っ?と|あのー+)(?!ー)").find(rem)?.let { m ->
            val end = start + m.value.length
            return end
        }
        // "えっと" / "ええと": require trailing comma, ellipsis, or whitespace so "えっとう" (越冬) is never touched.
        Regex("^(?:えっと|ええと)").find(rem)?.let { m ->
            val end = start + m.value.length
            if (end < input.length && (isImmediatelyFollowedByPauseOrEllipsis(input, end) || input[end] == ' ')) {
                return end
            }
        }
        // Pure prolonged vowels/nasals ("えー、", "んー、"): require an immediate comma/ellipsis right after.
        Regex("^(?:えー+|んー+)(?!ー)").find(rem)?.let { m ->
            val end = start + m.value.length
            if (isImmediatelyFollowedByPauseOrEllipsis(input, end)) {
                return end
            }
        }
        return -1
    }

    // -------------------------------------------------------------------------
    // Punctuation-aware Filler Excision
    // -------------------------------------------------------------------------

    private fun exciseFillerSpan(
        input: String,
        mStart: Int,
        mEnd: Int,
        capitalizeNext: Boolean,
    ): String {
        val len = input.length

        // Inspect left side (skipping horizontal spaces and existing markers)
        var leftScan = mStart
        var hadCapMarker = capitalizeNext
        while (leftScan > 0 && (input[leftScan - 1] == ' ' || input[leftScan - 1] == '\t' ||
                input[leftScan - 1] == GAP || input[leftScan - 1] == CAP_NEXT)
        ) {
            if (input[leftScan - 1] == CAP_NEXT) hadCapMarker = true
            leftScan--
        }

        val hasLeadingPause = leftScan > 0 && input[leftScan - 1] in PAUSE_PUNCT
        val leadingPauseChar = if (hasLeadingPause) input[leftScan - 1] else '\u0000'
        val beforeLeadingPauseIdx = if (hasLeadingPause) {
            var k = leftScan - 1
            while (k > 0 && (input[k - 1] == ' ' || input[k - 1] == '\t')) k--
            k
        } else leftScan

        val atSentenceStart = beforeLeadingPauseIdx == 0 || input[beforeLeadingPauseIdx - 1] in SENTENCE_END_PUNCT

        // Inspect right side (skipping horizontal spaces)
        var rightScan = mEnd
        while (rightScan < len && (input[rightScan] == ' ' || input[rightScan] == '\t')) {
            rightScan++
        }

        // Consume trailing pause punctuation or hesitation ellipsis ("...", "……", "—", ",", "，", "、")
        var trailingPauseChar = '\u0000'
        var hasTrailingPause = false
        var afterTrailingIdx = rightScan
        if (afterTrailingIdx < len) {
            when {
                input[afterTrailingIdx] in PAUSE_PUNCT -> {
                    hasTrailingPause = true
                    trailingPauseChar = input[afterTrailingIdx]
                    afterTrailingIdx++
                }
                input[afterTrailingIdx] == '…' -> {
                    hasTrailingPause = true
                    while (afterTrailingIdx < len && input[afterTrailingIdx] == '…') afterTrailingIdx++
                }
                input.startsWith("...", afterTrailingIdx) -> {
                    hasTrailingPause = true
                    while (afterTrailingIdx < len && input[afterTrailingIdx] == '.') afterTrailingIdx++
                }
            }
        }
        var rightContentIdx = afterTrailingIdx
        while (rightContentIdx < len && (input[rightContentIdx] == ' ' || input[rightContentIdx] == '\t')) {
            rightContentIdx++
        }

        val atSentenceEnd = rightContentIdx >= len || input[rightContentIdx] in SENTENCE_END_PUNCT

        val marker = buildString(2) {
            append(GAP)
            if (hadCapMarker) append(CAP_NEXT)
        }

        // Case 1: Sentence start ("Uh, I think" -> "I think"; "Uh. Let me check." -> "Let me check.")
        if (atSentenceStart) {
            var suffixStart = rightContentIdx
            if (atSentenceEnd && suffixStart < len && (input[suffixStart] == '.' || input[suffixStart] == '。')) {
                suffixStart++
                while (suffixStart < len && (input[suffixStart] == ' ' || input[suffixStart] == '\t')) {
                    suffixStart++
                }
            }
            val prefix = input.substring(0, leftScan)
            val suffix = input.substring(suffixStart)
            val needLeadingSpace = prefix.isNotEmpty() && prefix.last() != '\n' && prefix.last() != '\r' &&
                !isFullwidthPunct(prefix.last()) && suffix.isNotEmpty()
            return buildString(input.length) {
                append(prefix)
                if (needLeadingSpace) append(' ')
                append(marker)
                append(suffix)
            }
        }

        // Case 2: Sentence end ("I want to go, uh." -> "I want to go."; "我想去，呃。" -> "我想去。")
        if (atSentenceEnd) {
            val cutLeft = if (hasLeadingPause) beforeLeadingPauseIdx else leftScan
            return input.substring(0, cutLeft) + marker + input.substring(rightContentIdx)
        }

        // Case 3: Mid-sentence
        val leftPartEnd = if (hasLeadingPause) beforeLeadingPauseIdx else leftScan
        val leftPart = input.substring(0, leftPartEnd)
        val rightPart = input.substring(rightContentIdx)

        val hasKana = input.any { it in '\u3040'..'\u30FF' }
        val keepComma: Char? = when {
            !hasKana && (leadingPauseChar == '、' || trailingPauseChar == '、') -> '、'
            hasLeadingPause && hasTrailingPause -> {
                if (shouldKeepCommaBeforeFiller(leftPart)) leadingPauseChar else null
            }
            hasLeadingPause && !hasTrailingPause -> leadingPauseChar
            else -> null
        }

        return buildString(input.length) {
            append(leftPart)
            if (keepComma != null) {
                append(keepComma)
                if (isAsciiCommaOrDash(keepComma) && rightPart.isNotEmpty() && !isCjkChar(rightPart.first())) {
                    append(' ')
                }
                append(marker)
            } else {
                append(marker)
                if (needsSpaceBetween(leftPart, rightPart, hadOriginalSpace = mStart > leftScan || rightContentIdx > mEnd)) {
                    append(' ')
                }
            }
            append(rightPart)
        }
    }

    private fun shouldKeepCommaBeforeFiller(leftPart: String): Boolean {
        if (leftPart.isBlank()) return false
        val clauseStart = leftPart.indexOfLast { it in CLAUSE_BOUNDARY_PUNCT }.let { if (it < 0) 0 else it + 1 }
        val clause = leftPart.substring(clauseStart).trim()
        if (clause.isEmpty()) return false

        // CJK clause check
        if (clause.any { isCjkChar(it) }) {
            if (clause in CJK_AFFIRMATIVES_KEEP_COMMA) return true
            val last = clause.last()
            if (last.isDigit() || last in CJK_NUMERAL_CHARS) return false
            if (CJK_UNFINISHED_SUFFIXES.any { clause.endsWith(it) }) return false
            val cjkCount = clause.count { isCjkChar(it) }
            return cjkCount >= 5
        }

        // Space-delimited (Latin/Cyrillic) clause check
        val words = NON_CJK_WORD_REGEX.findAll(clause).map { it.value.lowercase(Locale.ROOT) }.toList()
        if (words.isEmpty()) return false
        val lastWord = words.last()
        return lastWord !in LATIN_UNFINISHED_BEFORE_COMMA && lastWord.none { it.isDigit() }
    }

    private fun needsSpaceBetween(leftPart: String, rightPart: String, hadOriginalSpace: Boolean): Boolean {
        if (!hadOriginalSpace || leftPart.isEmpty() || rightPart.isEmpty()) return false
        val l = leftPart.last()
        val r = rightPart.first()
        if (l.isWhitespace() || r.isWhitespace() || isFullwidthPunct(l) || isFullwidthPunct(r)) return false
        // If both sides are CJK characters (e.g. "我 uh 想去"), join directly without leaving an ASCII space.
        if (isCjkChar(l) && isCjkChar(r)) return false
        return true
    }

    // -------------------------------------------------------------------------
    // Stage 2A: Space-Delimited Stutter / Repetition Removal
    // -------------------------------------------------------------------------

    private fun collapseSpacedRepetitions(input: String): String {
        var current = collapseSingleWordRepetitions(input)
        var phraseChanged = false
        for (k in 4 downTo 2) {
            val next = collapsePhraseRepetitions(current, k)
            if (next != current) {
                current = next
                phraseChanged = true
            }
        }
        if (phraseChanged) {
            current = collapseSingleWordRepetitions(current)
        }
        return current
    }

    private fun collapseSingleWordRepetitions(input: String): String {
        var text = input
        while (true) {
            val words = NON_CJK_WORD_REGEX.findAll(text).toList()
            if (words.size < 2) break
            var collapsed = false
            for (idx in 0 until words.size - 1) {
                val w1 = words[idx]
                val w2 = words[idx + 1]
                val sep = text.substring(w1.range.last + 1, w2.range.first)
                if (!isValidWordRepetitionSeparator(sep)) continue
                val hasGap = GAP in sep
                if (!canCollapseSingleWordPair(w1.value, w2.value, hasGap)) continue

                val kept = if (w1.value == "i" && w2.value == "I") "I" else w1.value
                val preserveCap = CAP_NEXT in sep
                text = buildString(text.length) {
                    append(text, 0, w1.range.first)
                    if (preserveCap) append(CAP_NEXT)
                    append(kept)
                    append(text, w2.range.last + 1, text.length)
                }
                collapsed = true
                break
            }
            if (!collapsed) break
        }
        return text
    }

    private fun canCollapseSingleWordPair(w1: String, w2: String, hasGap: Boolean): Boolean {
        val lower = w1.lowercase(Locale.ROOT)
        if (lower != w2.lowercase(Locale.ROOT)) return false
        // Never collapse digits, alphanumeric tokens, or hyphenated tokens ("bye-bye", "fifty-fifty").
        if (w1.any { it.isDigit() || it == '-' || it == '\u2011' }) return false

        if (lower.length == 1) {
            if (lower !in ALLOWED_SINGLE_LETTER_REPEATS) return false
            if (lower == "a" && w1 == "A" && w2 == "A" && !hasGap) return false
            if (lower !in setOf("i", "a") && !(w1[0].isLowerCase() && w2[0].isLowerCase())) return false
            return true
        }

        // Protect proper nouns and acronyms ("Bora Bora", "Duran Duran", "API API") unless a filler was removed between them,
        // while allowing English first-person contractions ("I'm", "I've", "I'll", "I'd") which are always capitalized.
        if (w1[0].isUpperCase() && w2[0].isUpperCase() && !isEnglishFirstPersonI(lower) && !hasGap) return false

        if (lower in PROTECTED_DOUBLE_WORDS) return false

        return true
    }

    private fun isEnglishFirstPersonI(lower: String): Boolean =
        lower == "i" || lower.startsWith("i'") || lower.startsWith("i’")

    private fun collapsePhraseRepetitions(input: String, k: Int): String {
        var text = input
        while (true) {
            val words = NON_CJK_WORD_REGEX.findAll(text).toList()
            if (words.size < k * 2) break
            var collapsed = false
            for (i in 0..words.size - k * 2) {
                val aWords = words.subList(i, i + k)
                val bWords = words.subList(i + k, i + k * 2)

                // Check word-by-word case-insensitive equality and absence of digits
                if ((0 until k).any { j ->
                        val aw = aWords[j].value
                        val bw = bWords[j].value
                        aw.any { it.isDigit() } || !aw.equals(bw, ignoreCase = true)
                    }
                ) continue

                // Internal separators inside each phrase must be plain spaces only
                if ((0 until k - 1).any { j ->
                        !isPlainHorizontalSpace(text.substring(aWords[j].range.last + 1, aWords[j + 1].range.first)) ||
                            !isPlainHorizontalSpace(text.substring(bWords[j].range.last + 1, bWords[j + 1].range.first))
                    }
                ) continue

                val sep = text.substring(aWords.last().range.last + 1, bWords.first().range.first)
                if (!isValidWordRepetitionSeparator(sep)) continue
                val hasGap = GAP in sep

                // Protect proper-noun phrases like "New York, New York" unless separated by a removed filler
                val allBTitleCase = bWords.all { bw ->
                    bw.value[0].isUpperCase() && !isEnglishFirstPersonI(bw.value.lowercase(Locale.ROOT))
                }
                if (allBTitleCase && !hasGap) continue

                val normalizedPhrase = aWords.joinToString(" ") { it.value.lowercase(Locale.ROOT) }
                if (normalizedPhrase in PROTECTED_REPEATED_PHRASES && !hasGap) continue
                if (aWords.all { it.value.lowercase(Locale.ROOT) in PROTECTED_DOUBLE_WORDS } && !hasGap) continue

                // Without an explicit removed filler (GAP), require that phrase B continues into the same clause
                // so intentional repeats like "Thank you, thank you!" or "I know, I know." stay untouched.
                if (!hasGap && !hasSameClauseWordContinuation(text, bWords.last().range.last + 1, words.getOrNull(i + k * 2))) {
                    continue
                }

                text = buildString(text.length) {
                    append(text, 0, aWords.last().range.last + 1)
                    append(text, bWords.last().range.last + 1, text.length)
                }
                collapsed = true
                break
            }
            if (!collapsed) break
        }
        return text
    }

    private fun hasSameClauseWordContinuation(text: String, bEnd: Int, nextWord: MatchResult?): Boolean {
        if (nextWord == null) return false
        val after = text.substring(bEnd, nextWord.range.first)
        return isPlainHorizontalSpace(after)
    }

    private fun isPlainHorizontalSpace(s: String): Boolean =
        s.isNotEmpty() && s.all { it == ' ' || it == '\t' || it == GAP }

    private fun isValidWordRepetitionSeparator(sep: String): Boolean {
        if (sep.isEmpty()) return false
        var pauseCount = 0
        for (ch in sep) {
            when {
                ch == ' ' || ch == '\t' || ch == GAP || ch == CAP_NEXT -> Unit
                ch in PAUSE_PUNCT -> {
                    pauseCount++
                    if (pauseCount > 1) return false
                }
                else -> return false
            }
        }
        return true
    }

    // -------------------------------------------------------------------------
    // Stage 2B: CJK (Chinese / Cantonese / Japanese) Stutter Removal
    // -------------------------------------------------------------------------

    private fun collapseCjkRepetitions(input: String): String {
        if (input.none { isCjkChar(it) }) return input
        var text = input

        // 1. Stutter across a removed filler GAP: e.g. "我<GAP>我想" -> "我想", "我觉得，<GAP>我觉得" -> "我觉得"
        text = collapseCjkAcrossGap(text)

        // 2. Unpunctuated 3+ identical Han characters anywhere ("你还还还还还想" -> "你还想"),
        //    plus clause-initial 2x pronoun/demonstrative stutter ("我我想" -> "我想", "这这个" -> "这个").
        text = collapseTripleOrMoreHanCharStutter(text)
        text = CJK_CLAUSE_START_PRONOUN_STUTTER.replace(text) { it.value.first().toString() }

        // 3. 3+ comma/space-separated identical CJK stutters anywhere ("你还，还，还想" -> "你还想"),
        //    plus 2x comma/space-separated clause-initial CJK stutters ("我，我想问" -> "我想问", "我觉得，我觉得可以" -> "我觉得可以").
        text = collapseTripleSeparatedCjkStutter(text)
        text = collapseCommaSeparatedCjkStutter(text)

        // 4. Unpunctuated 3..6 Han-character phrase stutter ("我觉得我觉得这个很好" -> "我觉得这个很好",
        //    never touches 2-char ABAB verb reduplication like "商量商量").
        text = collapseUnpunctuatedHanPhraseStutter(text)

        return text
    }

    private fun collapseTripleOrMoreHanCharStutter(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (!isHanChar(ch)) {
                sb.append(ch)
                i++
                continue
            }
            var end = i + 1
            while (end < input.length && input[end] == ch) end++
            val runLen = end - i
            if (runLen >= 3) {
                val isStandaloneClause = isAtClauseStart(input, i) && (end >= input.length || !isCjkChar(input[end]))
                val protect = ch in CJK_NUMERAL_CHARS ||
                    ch in CJK_LAUGH_CHARS ||
                    (ch in CJK_STANDALONE_EMPHATIC_CHARS && isStandaloneClause) ||
                    (runLen == 3 && ch in CJK_LEXICAL_AA_OVERLAP_CHARS)
                if (protect) {
                    sb.append(input, i, end)
                } else {
                    sb.append(ch)
                }
            } else {
                sb.append(input, i, end)
            }
            i = end
        }
        return sb.toString()
    }

    private fun collapseTripleSeparatedCjkStutter(input: String): String {
        var text = input
        val sepSet = setOf('，', ',', '、', ' ')
        while (true) {
            var changed = false
            outer@ for (i in text.indices) {
                if (!isCjkChar(text[i])) continue
                for (len in 4 downTo 1) {
                    if (i + len > text.length) continue
                    val unit = text.substring(i, i + len)
                    if (!unit.all { isCjkChar(it) }) continue
                    if (unit.all { it in CJK_NUMERAL_CHARS } || unit.all { it in CJK_LAUGH_CHARS }) continue

                    var count = 1
                    var cursor = i + len
                    var lastUnitEnd = cursor
                    while (cursor < text.length) {
                        val sepStart = cursor
                        var pauseCount = 0
                        while (cursor < text.length && (text[cursor] in sepSet || text[cursor] == GAP || text[cursor] == CAP_NEXT)) {
                            if (text[cursor] in PAUSE_PUNCT) pauseCount++
                            cursor++
                        }
                        if (cursor == sepStart || pauseCount > 1) break
                        if (cursor + len <= text.length && text.regionMatches(cursor, unit, 0, len)) {
                            count++
                            cursor += len
                            lastUnitEnd = cursor
                        } else {
                            break
                        }
                    }

                    if (count >= 3) {
                        val isStandaloneEmphatic = isAtClauseStart(text, i) &&
                            (lastUnitEnd >= text.length || !isCjkChar(text[lastUnitEnd])) &&
                            ((len == 1 && unit[0] in CJK_STANDALONE_EMPHATIC_CHARS) || unit in CJK_PROTECTED_REPEAT_PHRASES)
                        if (!isStandaloneEmphatic) {
                            text = text.substring(0, i + len) + text.substring(lastUnitEnd)
                            changed = true
                            break@outer
                        }
                    }
                }
            }
            if (!changed) break
        }
        return text
    }

    private fun collapseCjkAcrossGap(input: String): String {
        var text = input
        while (GAP in text) {
            var changed = false
            var idx = text.indexOf(GAP)
            while (idx >= 0) {
                // Find left CJK suffix ending before optional spaces/pause before GAP
                var leftEnd = idx
                while (leftEnd > 0 && (text[leftEnd - 1] == ' ' || text[leftEnd - 1] == '\t' || text[leftEnd - 1] in PAUSE_PUNCT)) {
                    leftEnd--
                }
                // Find right CJK prefix starting after GAP and optional spaces/CAP_NEXT/pause
                var rightStart = idx + 1
                while (rightStart < text.length && (text[rightStart] == ' ' || text[rightStart] == '\t' ||
                        text[rightStart] == GAP || text[rightStart] == CAP_NEXT || text[rightStart] in PAUSE_PUNCT)
                ) {
                    rightStart++
                }

                var matchedLen = 0
                for (len in 8 downTo 1) {
                    if (leftEnd - len < 0 || rightStart + len > text.length) continue
                    val leftSub = text.substring(leftEnd - len, leftEnd)
                    val rightSub = text.substring(rightStart, rightStart + len)
                    if (leftSub == rightSub &&
                        leftSub.all { isCjkChar(it) } &&
                        !leftSub.all { it in CJK_NUMERAL_CHARS } &&
                        !leftSub.all { it in CJK_LAUGH_CHARS }
                    ) {
                        matchedLen = len
                        break
                    }
                }

                if (matchedLen > 0) {
                    text = text.substring(0, leftEnd) + text.substring(rightStart + matchedLen)
                    changed = true
                    break
                }
                idx = text.indexOf(GAP, idx + 1)
            }
            if (!changed) break
        }
        return text
    }

    private fun collapseCommaSeparatedCjkStutter(input: String): String {
        var text = input
        val commaSet = setOf('，', ',', '、', ' ')
        while (true) {
            var changed = false
            for (commaIdx in text.indices) {
                if (text[commaIdx] !in commaSet) continue

                var rightStart = commaIdx + 1
                while (rightStart < text.length && (text[rightStart] == ' ' || text[rightStart] == GAP || text[rightStart] == CAP_NEXT)) {
                    rightStart++
                }

                var matchedLen = 0
                for (len in 6 downTo 1) {
                    val leftStart = commaIdx - len
                    if (leftStart < 0 || rightStart + len > text.length) continue
                    // Require clause-start anchor before the first copy so clause-ending words ("喜欢我，我也...") never match!
                    if (!isAtClauseStart(text, leftStart)) continue

                    val sub = text.substring(leftStart, commaIdx)
                    if (sub != text.substring(rightStart, rightStart + len)) continue
                    if (!sub.all { isCjkChar(it) }) continue
                    if (sub.all { it in CJK_NUMERAL_CHARS } || sub.all { it in CJK_LAUGH_CHARS }) continue

                    // Require immediate CJK continuation in the same clause after the second copy
                    val afterSecond = rightStart + len
                    if (afterSecond >= text.length || !isCjkChar(text[afterSecond])) continue

                    if (len == 1) {
                        // Single-char comma stutter is restricted to safe Mandarin/Cantonese function/pronoun chars
                        if (sub[0] !in CJK_SAFE_SINGLE_STUTTER_CHARS) continue
                    } else {
                        if (sub in CJK_PROTECTED_REPEAT_PHRASES) continue
                    }

                    matchedLen = len
                    break
                }

                if (matchedLen > 0) {
                    text = text.substring(0, commaIdx - matchedLen) + text.substring(rightStart)
                    changed = true
                    break
                }
            }
            if (!changed) break
        }
        return text
    }

    private fun collapseUnpunctuatedHanPhraseStutter(input: String): String {
        var text = input
        while (true) {
            var changed = false
            var i = 0
            while (i < text.length) {
                if (!isHanChar(text[i])) {
                    i++
                    continue
                }
                var matchedLen = 0
                for (len in 6 downTo 3) {
                    if (i + len * 2 > text.length) continue
                    val a = text.substring(i, i + len)
                    val b = text.substring(i + len, i + len * 2)
                    if (a != b) continue
                    if (!a.all { isHanChar(it) }) continue
                    if (a.all { it in CJK_NUMERAL_CHARS } || a in CJK_PROTECTED_REPEAT_PHRASES) continue
                    // Skip onomatopoeic / reduplicated patterns like "哗啦啦"
                    if ((0 until a.length - 1).any { k -> a[k] == a[k + 1] }) continue

                    matchedLen = len
                    break
                }
                if (matchedLen > 0) {
                    text = text.substring(0, i + matchedLen) + text.substring(i + matchedLen * 2)
                    changed = true
                    break
                }
                i++
            }
            if (!changed) break
        }
        return text
    }

    // -------------------------------------------------------------------------
    // Stage 3: Final Punctuation, Spacing, and Capitalization Cleanup
    // -------------------------------------------------------------------------

    private fun finalizeText(input: String): String {
        val sb = StringBuilder(input.length)
        var pendingCap = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when (ch) {
                GAP -> i++
                CAP_NEXT -> {
                    pendingCap = true
                    i++
                }
                else -> {
                    if (pendingCap) {
                        if (ch in SENTENCE_END_PUNCT) {
                            pendingCap = false
                            sb.append(ch)
                            i++
                        } else if (ch.isLetter()) {
                            // Find end of word to protect camelCase brands like "iPhone", "eBay", "macOS"
                            var wEnd = i + 1
                            while (wEnd < input.length && (input[wEnd].isLetterOrDigit() || input[wEnd] == '\'' || input[wEnd] == '’')) {
                                wEnd++
                            }
                            val word = input.substring(i, wEnd)
                            val hasInternalUpper = word.drop(1).any { it.isUpperCase() }
                            if (ch.isLowerCase() && !hasInternalUpper &&
                                Character.UnicodeScript.of(ch.code) in setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC)
                            ) {
                                sb.append(ch.titlecaseChar())
                                sb.append(input, i + 1, wEnd)
                            } else {
                                sb.append(word)
                            }
                            pendingCap = false
                            i = wEnd
                        } else {
                            sb.append(ch)
                            i++
                        }
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
            }
        }

        var out = sb.toString()
        // Clean horizontal double spaces, spaces before standard punctuation, and orphan commas left at boundaries.
        out = out.replace(Regex(" {2,}"), " ")
        out = out.replace(Regex(" +(?=[,.;:!?])"), "")
        out = out.replace(Regex("^(?:\\s*[，,、—–]+)+\\s*"), "")
        out = out.replace(Regex("(?<=[.。!！？?\\n])(\\s*)[，,、]+\\s*"), "$1")
        out = out.replace(Regex("[，,、]+\\s*(?=[.。!！？?;；\\n])"), "")
        out = out.replace(Regex("[，,、]+\\s*$"), "")
        return out.trim()
    }

    // -------------------------------------------------------------------------
    // Character & Boundary Helpers
    // -------------------------------------------------------------------------

    private fun isHanChar(c: Char): Boolean =
        Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN

    private fun isCjkChar(c: Char): Boolean {
        val s = Character.UnicodeScript.of(c.code)
        return s == Character.UnicodeScript.HAN ||
            s == Character.UnicodeScript.HIRAGANA ||
            s == Character.UnicodeScript.KATAKANA
    }

    private fun isFullwidthPunct(c: Char): Boolean =
        c in setOf('，', '。', '！', '？', '、', '；', '：', '（', '）', '「', '」', '『', '』', '《', '》', '…')

    private fun isAsciiCommaOrDash(c: Char): Boolean =
        c == ',' || c == '—' || c == '–'

    private fun prevNonMarkerChar(s: String, index: Int): Char? {
        var k = index - 1
        while (k >= 0 && (s[k] == GAP || s[k] == CAP_NEXT)) k--
        return if (k >= 0) s[k] else null
    }

    private fun nextNonMarkerChar(s: String, index: Int): Char? {
        var k = index
        while (k < s.length && (s[k] == GAP || s[k] == CAP_NEXT)) k++
        return if (k < s.length) s[k] else null
    }

    private fun hasImmediateGapBefore(s: String, index: Int): Boolean {
        var k = index - 1
        while (k >= 0 && (s[k] == ' ' || s[k] == '\t' || s[k] == CAP_NEXT)) k--
        return k >= 0 && s[k] == GAP
    }

    private fun isAtSentenceStart(s: String, index: Int): Boolean {
        var k = index - 1
        while (k >= 0 && (s[k] == ' ' || s[k] == '\t' || s[k] == GAP || s[k] == CAP_NEXT)) k--
        return k < 0 || s[k] in SENTENCE_END_PUNCT
    }

    private fun isAtClauseStart(s: String, index: Int): Boolean {
        var k = index - 1
        while (k >= 0 && (s[k] == ' ' || s[k] == '\t' || s[k] == GAP || s[k] == CAP_NEXT)) k--
        return k < 0 || s[k] in CLAUSE_BOUNDARY_PUNCT
    }

    private fun isPrecededByMidSentencePause(s: String, index: Int): Boolean {
        var k = index - 1
        while (k >= 0 && (s[k] == ' ' || s[k] == '\t' || s[k] == GAP || s[k] == CAP_NEXT)) k--
        if (k <= 0) return false
        return s[k] in PAUSE_PUNCT
    }

    private fun isImmediatelyFollowedByPauseOrEllipsis(s: String, index: Int): Boolean {
        var k = index
        while (k < s.length && (s[k] == ' ' || s[k] == '\t')) k++
        if (k >= s.length) return false
        return s[k] in PAUSE_PUNCT || s[k] == '…' || s.startsWith("..", k)
    }

    private fun isFollowedByQuestionOrExclamation(s: String, index: Int): Boolean {
        var k = index
        while (k < s.length && (s[k] == ' ' || s[k] == '\t' || s[k] == GAP || s[k] == CAP_NEXT)) k++
        if (k >= s.length) return false
        return s[k] == '?' || s[k] == '？' || s[k] == '!' || s[k] == '！'
    }

    private fun isEnclosedInQuotes(s: String, start: Int, end: Int): Boolean {
        val prev = prevNonMarkerChar(s, start) ?: return false
        val next = nextNonMarkerChar(s, end) ?: return false
        return prev in OPEN_QUOTES && next in CLOSE_QUOTES
    }
}
