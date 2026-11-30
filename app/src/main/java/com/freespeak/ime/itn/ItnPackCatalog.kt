package com.freespeak.ime.itn

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.Locale

@Serializable
data class ItnFile(val name: String, val url: String, val bytes: Long, val sha256: String)

@Serializable
data class ItnPack(
    val language: String,
    val revision: String,
    val files: List<ItnFile>,
    val engine: String = ENGINE_NEMO,
) {
    val diskBytes: Long get() = files.sumOf { it.bytes }
    val isBundled: Boolean get() = language in ItnPackCatalog.bundledLanguages

    companion object {
        const val ENGINE_NEMO = "nemo"
        const val ENGINE_WETEXT = "wetext"
        val supportedEngines = setOf(ENGINE_NEMO, ENGINE_WETEXT)
    }
}

@Serializable
data class ItnPackCatalog(val format: Int = 1, val packs: List<ItnPack>) {
    companion object {
        val languages = listOf("en", "zh", "de", "fr", "es", "ja", "ru", "pt")
        val bundledLanguages = setOf("en", "zh")
        val downloadableLanguages = languages.filterNot { it in bundledLanguages }.toSet()

        val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        fun parse(text: String): ItnPackCatalog = json.decodeFromString<ItnPackCatalog>(text).also { catalog ->
            require(catalog.format == 1) { "Unsupported ITN pack format" }
            require(catalog.packs.size <= languages.size && catalog.packs.map { it.language }.distinct().size == catalog.packs.size)
            catalog.packs.forEach { pack ->
                require(pack.language in languages && pack.revision.matches(Regex("[a-zA-Z0-9._-]{1,80}")))
                require(pack.engine in ItnPack.supportedEngines) { "Unsupported ITN engine: ${pack.engine}" }
                require(pack.files.map { it.name }.sorted() == listOf("classify.far", "verbalize.far"))
                pack.files.forEach { file ->
                    require(file.bytes in 1..536_870_912L && file.sha256.matches(Regex("[a-f0-9]{64}")))
                    requireHttps(file.url)
                }
            }
        }

        fun requireHttps(url: String) {
            val uri = URI(url)
            require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null) { "An HTTPS URL is required" }
        }
    }
}

private val LATIN_ITN_LANGUAGES = setOf("en", "de", "fr", "es", "pt")
private val NON_LATIN_LANGUAGE_CODES = setOf(
    "zh", "yue", "ja", "ko", "ru", "uk", "sr", "mk", "bg", "be",
    "ar", "fa", "he", "hi", "bn", "mr", "th", "el", "hy",
)

private val LATIN_NUMBER_CUES: Map<String, Set<String>> = mapOf(
    "en" to setOf(
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
        "hundred", "thousand", "million", "billion", "percent", "dollars", "first", "second", "third",
    ),
    "de" to setOf(
        "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn",
        "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig", "achtzig", "neunzig",
        "hundert", "tausend", "millionen", "prozent", "uhr",
    ),
    "fr" to setOf(
        "treize", "quatorze", "quinze", "seize", "vingt", "trente", "quarante", "cinquante",
        "soixante", "cent", "cents", "mille", "pourcent", "heures",
    ),
    "es" to setOf(
        "trece", "catorce", "quince", "dieciséis", "veinte", "veintiún", "veintidós", "veintitrés",
        "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa",
        "cien", "ciento", "doscientos", "trescientos", "mil", "millones", "porciento",
    ),
    "pt" to setOf(
        "treze", "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove",
        "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa",
        "cem", "cento", "duzentos", "trezentos", "mil", "milhões", "reais",
    ),
)

private fun hasHanScript(text: String): Boolean =
    text.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }

private fun hasKanaScript(text: String): Boolean =
    text.codePoints().anyMatch {
        val s = Character.UnicodeScript.of(it)
        s == Character.UnicodeScript.HIRAGANA || s == Character.UnicodeScript.KATAKANA
    }

private fun hasHangulScript(text: String): Boolean =
    text.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HANGUL }

private fun hasCyrillicScript(text: String): Boolean =
    text.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.CYRILLIC }

private fun hasLatinScript(text: String): Boolean =
    text.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.LATIN }

/**
 * Automatically resolves the ITN language pack to apply from translation target, model-detected
 * language, model source hint, script checks, and user's preferred languages—while preventing
 * cross-script corruption (such as sending pure English into a CJK FST) and never guessing shared
 * scripts against unsupported languages (such as Ukrainian or Cantonese).
 */
internal fun resolveItnLanguage(
    target: String?,
    detected: String?,
    source: String,
    text: String = "",
    preferredLanguages: Set<String> = emptySet(),
): String? {
    fun code(value: String?) = value?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_')

    val explicitTarget = code(target)?.takeUnless { it == "same" || it == "auto" }
    val explicit = explicitTarget
        ?: code(detected)?.takeUnless { it == "auto" }
        ?: code(source)?.takeUnless { it == "auto" }

    if (explicit != null) {
        if (text.isNotBlank()) {
            val cjkMismatch = ((explicit == "zh" || explicit == "yue") && !hasHanScript(text)) ||
                (explicit == "ja" && !hasHanScript(text) && !hasKanaScript(text)) ||
                (explicit == "ko" && !hasHangulScript(text) && !hasHanScript(text))
            if (cjkMismatch) {
                return inferFromScriptAndPreferences(text, preferredLanguages)
            }
        }
        return explicit.takeIf { it in ItnPackCatalog.languages }
    }

    return if (text.isNotBlank()) inferFromScriptAndPreferences(text, preferredLanguages) else null
}

private fun inferFromScriptAndPreferences(text: String, preferredLanguages: Set<String>): String? {
    fun code(value: String) = value.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
    val prefs = preferredLanguages.map(::code).filter { it.isNotBlank() }.toSet()

    if (hasKanaScript(text)) return "ja"
    if (hasHanScript(text)) {
        val hanPrefs = prefs.intersect(setOf("zh", "yue", "ja"))
        return when {
            hanPrefs == setOf("ja") -> "ja"
            hanPrefs == setOf("zh") || ("zh" in hanPrefs && "ja" !in hanPrefs && "yue" !in hanPrefs) -> "zh"
            "zh" in hanPrefs && "ja" in hanPrefs -> {
                if ('円' in text) "ja" else "zh"
            }
            "zh" in hanPrefs && "yue" in hanPrefs -> "zh"
            else -> null
        }
    }
    if (hasCyrillicScript(text)) {
        val cyrPrefs = prefs.intersect(setOf("ru", "uk", "sr", "mk", "bg", "be"))
        return if (cyrPrefs == setOf("ru")) "ru" else null
    }
    if (hasLatinScript(text)) {
        val latinPrefs = prefs.filterNot { it in NON_LATIN_LANGUAGE_CODES }
        if (latinPrefs.size == 1) {
            return latinPrefs.single().takeIf { it in LATIN_ITN_LANGUAGES }
        }
        val candidates = latinPrefs.intersect(LATIN_ITN_LANGUAGES)
        if (candidates.size > 1) {
            val words = Regex("[\\p{L}]+").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
            var bestLang: String? = null
            var bestScore = 0
            var tied = false
            for (cand in candidates) {
                val cues = LATIN_NUMBER_CUES[cand].orEmpty()
                val score = words.count { word ->
                    word in cues || (cand == "de" && cues.any { cue -> cue.length >= 6 && word.endsWith(cue) })
                }
                if (score > bestScore) {
                    bestScore = score
                    bestLang = cand
                    tied = false
                } else if (score > 0 && score == bestScore) {
                    tied = true
                }
            }
            if (!tied && bestScore > 0) return bestLang
        }
    }
    return null
}
