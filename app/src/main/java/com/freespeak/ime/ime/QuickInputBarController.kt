package com.freespeak.ime.ime

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.freespeak.ime.R

enum class QuickInputMode(
    @get:DrawableRes val nextModeIconRes: Int,
    @get:StringRes val nextModeContentDescRes: Int,
) {
    PUNCTUATION(
        nextModeIconRes = R.drawable.ic_quick_mode_emoji,
        nextModeContentDescRes = R.string.ime_cd_quick_mode_emoji,
    ),
    EMOJI(
        nextModeIconRes = R.drawable.ic_quick_mode_number,
        nextModeContentDescRes = R.string.ime_cd_quick_mode_number,
    ),
    NUMBER_MATH(
        nextModeIconRes = R.drawable.ic_quick_mode_punct,
        nextModeContentDescRes = R.string.ime_cd_quick_mode_punct,
    );

    fun next(): QuickInputMode = when (this) {
        PUNCTUATION -> EMOJI
        EMOJI -> NUMBER_MATH
        NUMBER_MATH -> PUNCTUATION
    }
}

sealed interface QuickInputItem {
    data class Single(
        val latin: String,
        val cjk: String = latin,
    ) : QuickInputItem

    data class Paired(
        val latinOpen: String,
        val latinClose: String,
        val cjkOpen: String = latinOpen,
        val cjkClose: String = latinClose,
    ) : QuickInputItem
}

data class QuickInputTapResult(
    val committedText: String,
    val updatedLabel: String,
)

/**
 * Manages the 3-mode top quick input bar (Punctuation, Emoji, Number & Math),
 * automatic CJK / Latin full-width switching, and paired symbol left/right toggling.
 */
class QuickInputBarController(
    initialUseCjk: Boolean = false,
) {
    var mode: QuickInputMode = QuickInputMode.PUNCTUATION
        private set

    var useCjkPunctuation: Boolean = initialUseCjk
        private set

    private val pendingCloseBySlot = mutableMapOf<Pair<QuickInputMode, Int>, String>()

    fun cycleMode(): QuickInputMode {
        mode = mode.next()
        return mode
    }

    fun updateUseCjk(useCjk: Boolean): Boolean {
        if (useCjkPunctuation == useCjk) return false
        useCjkPunctuation = useCjk
        return true
    }

    fun resetPairedStates() {
        pendingCloseBySlot.clear()
    }

    fun currentLabels(): List<String> {
        val list = itemsFor(mode)
        return List(list.size) { index -> labelAt(mode, index, list[index]) }
    }

    fun onItemTapped(index: Int): QuickInputTapResult? {
        val list = itemsFor(mode)
        val item = list.getOrNull(index) ?: return null
        val key = mode to index

        return when (item) {
            is QuickInputItem.Single -> {
                val text = if (useCjkPunctuation) item.cjk else item.latin
                QuickInputTapResult(committedText = text, updatedLabel = text)
            }
            is QuickInputItem.Paired -> {
                val waitingClose = pendingCloseBySlot[key]
                if (waitingClose != null) {
                    pendingCloseBySlot.remove(key)
                    val reopenedLabel = if (useCjkPunctuation) item.cjkOpen else item.latinOpen
                    QuickInputTapResult(committedText = waitingClose, updatedLabel = reopenedLabel)
                } else {
                    val openText = if (useCjkPunctuation) item.cjkOpen else item.latinOpen
                    val closeText = if (useCjkPunctuation) item.cjkClose else item.latinClose
                    pendingCloseBySlot[key] = closeText
                    QuickInputTapResult(committedText = openText, updatedLabel = closeText)
                }
            }
        }
    }

    private fun labelAt(targetMode: QuickInputMode, index: Int, item: QuickInputItem): String {
        return when (item) {
            is QuickInputItem.Single -> if (useCjkPunctuation) item.cjk else item.latin
            is QuickInputItem.Paired -> {
                pendingCloseBySlot[targetMode to index]
                    ?: if (useCjkPunctuation) item.cjkOpen else item.latinOpen
            }
        }
    }

    companion object {
        fun itemsFor(mode: QuickInputMode): List<QuickInputItem> = when (mode) {
            QuickInputMode.PUNCTUATION -> PUNCTUATION_ITEMS
            QuickInputMode.EMOJI -> EMOJI_ITEMS
            QuickInputMode.NUMBER_MATH -> NUMBER_MATH_ITEMS
        }

        // Ordered left-to-right; the bar defaults scrolled to the right end so the rightmost ~10
        // high-frequency items sit directly under the thumb, matching the panel design.
        val PUNCTUATION_ITEMS: List<QuickInputItem> = listOf(
            QuickInputItem.Single(latin = "...", cjk = "…"),
            QuickInputItem.Single(latin = "~", cjk = "～"),
            QuickInputItem.Single(latin = "-", cjk = "—"),
            QuickInputItem.Single(latin = "/"),
            QuickInputItem.Paired(latinOpen = "[", latinClose = "]", cjkOpen = "【", cjkClose = "】"),
            QuickInputItem.Single(latin = "'", cjk = "、"),
            QuickInputItem.Single(latin = "!", cjk = "！"),
            QuickInputItem.Single(latin = "@"),
            QuickInputItem.Single(latin = "#"),
            QuickInputItem.Paired(latinOpen = "<", latinClose = ">", cjkOpen = "《", cjkClose = "》"),
            QuickInputItem.Single(latin = ";", cjk = "；"),
            QuickInputItem.Single(latin = ":", cjk = "："),
            QuickInputItem.Paired(latinOpen = "(", latinClose = ")", cjkOpen = "（", cjkClose = "）"),
            QuickInputItem.Paired(latinOpen = "\"", latinClose = "\"", cjkOpen = "“", cjkClose = "”"),
            QuickInputItem.Single(latin = "?", cjk = "？"),
            QuickInputItem.Single(latin = ",", cjk = "，"),
            QuickInputItem.Single(latin = ".", cjk = "。"),
        )

        val EMOJI_ITEMS: List<QuickInputItem> = listOf(
            "🎉", "✨", "🔥", "💯", "👀", "😎", "🥰",
            "🤗", "🤔", "😅", "😭", "🤣", "😊", "\u2764\uFE0F", "🙏", "👍", "😂",
        ).map { QuickInputItem.Single(it) }

        val NUMBER_MATH_ITEMS: List<QuickInputItem> = listOf(
            QuickInputItem.Single("≠"),
            QuickInputItem.Single("≈"),
            QuickInputItem.Single("±"),
            QuickInputItem.Paired(latinOpen = "(", latinClose = ")"),
            QuickInputItem.Single("%"),
            QuickInputItem.Single("."),
            QuickInputItem.Single("="),
            QuickInputItem.Single("÷"),
            QuickInputItem.Single("×"),
            QuickInputItem.Single("-"),
            QuickInputItem.Single("+"),
            QuickInputItem.Single("1"),
            QuickInputItem.Single("2"),
            QuickInputItem.Single("3"),
            QuickInputItem.Single("4"),
            QuickInputItem.Single("5"),
            QuickInputItem.Single("6"),
            QuickInputItem.Single("7"),
            QuickInputItem.Single("8"),
            QuickInputItem.Single("9"),
            QuickInputItem.Single("0"),
        )
    }
}
