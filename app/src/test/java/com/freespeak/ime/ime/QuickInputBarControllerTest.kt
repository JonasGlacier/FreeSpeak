package com.freespeak.ime.ime

import com.freespeak.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickInputBarControllerTest {

    @Test
    fun `cycles across punctuation, emoji, and number modes with next-mode indicator icons`() {
        val controller = QuickInputBarController()

        assertEquals(QuickInputMode.PUNCTUATION, controller.mode)
        assertEquals(R.drawable.ic_quick_mode_emoji, controller.mode.nextModeIconRes)

        assertEquals(QuickInputMode.EMOJI, controller.cycleMode())
        assertEquals(R.drawable.ic_quick_mode_number, controller.mode.nextModeIconRes)

        assertEquals(QuickInputMode.NUMBER_MATH, controller.cycleMode())
        assertEquals(R.drawable.ic_quick_mode_punct, controller.mode.nextModeIconRes)

        assertEquals(QuickInputMode.PUNCTUATION, controller.cycleMode())
    }

    @Test
    fun `rightmost items match high-frequency punctuation and digits`() {
        val latinController = QuickInputBarController(initialUseCjk = false)
        assertEquals(
            listOf("@", "#", "<", ";", ":", "(", "\"", "?", ",", "."),
            latinController.currentLabels().takeLast(10),
        )

        val cjkController = QuickInputBarController(initialUseCjk = true)
        assertEquals(
            listOf("@", "#", "《", "；", "：", "（", "“", "？", "，", "。"),
            cjkController.currentLabels().takeLast(10),
        )

        cjkController.cycleMode() // EMOJI
        assertTrue(cjkController.currentLabels().isNotEmpty())

        cjkController.cycleMode() // NUMBER_MATH
        assertEquals(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            cjkController.currentLabels().takeLast(10),
        )
    }

    @Test
    fun `paired punctuation toggles from opening to closing and back`() {
        val controller = QuickInputBarController(initialUseCjk = false)
        val angleIndex = controller.currentLabels().indexOf("<")
        val parenIndex = controller.currentLabels().indexOf("(")

        val openAngle = controller.onItemTapped(angleIndex)!!
        assertEquals("<", openAngle.committedText)
        assertEquals(">", openAngle.updatedLabel)
        assertEquals(">", controller.currentLabels()[angleIndex])

        val closeAngle = controller.onItemTapped(angleIndex)!!
        assertEquals(">", closeAngle.committedText)
        assertEquals("<", closeAngle.updatedLabel)
        assertEquals("<", controller.currentLabels()[angleIndex])

        // Verify CJK paired quotes and brackets
        assertTrue(controller.updateUseCjk(true))
        assertFalse(controller.updateUseCjk(true))
        val quoteIndex = controller.currentLabels().indexOf("“")

        val openQuote = controller.onItemTapped(quoteIndex)!!
        assertEquals("“", openQuote.committedText)
        assertEquals("”", openQuote.updatedLabel)

        val closeQuote = controller.onItemTapped(quoteIndex)!!
        assertEquals("”", closeQuote.committedText)
        assertEquals("“", closeQuote.updatedLabel)

        assertEquals("（", controller.currentLabels()[parenIndex])
    }

    @Test
    fun `open pair keeps matching full-width closing symbol even if CJK state flips mid-pair`() {
        val controller = QuickInputBarController(initialUseCjk = true)
        val parenIndex = controller.currentLabels().indexOf("（")

        // User opens full-width paren, then dictates English inside the parens.
        assertEquals(QuickInputTapResult("（", "）"), controller.onItemTapped(parenIndex))
        controller.updateUseCjk(false)

        // Closing symbol stays full-width to match the opening paren, then resets to half-width.
        assertEquals("）", controller.currentLabels()[parenIndex])
        assertEquals(QuickInputTapResult("）", "("), controller.onItemTapped(parenIndex))
        assertEquals("(", controller.currentLabels()[parenIndex])
    }

    @Test
    fun `paired state survives mode round-trip and clears on reset`() {
        val controller = QuickInputBarController(initialUseCjk = false)
        val parenIndex = controller.currentLabels().indexOf("(")
        controller.onItemTapped(parenIndex)
        assertEquals(")", controller.currentLabels()[parenIndex])

        // Hop to NUMBER_MATH, use math parens independently, then return to PUNCTUATION.
        controller.cycleMode() // EMOJI
        controller.cycleMode() // NUMBER_MATH
        val mathParenIndex = controller.currentLabels().indexOf("(")
        assertEquals(QuickInputTapResult("(", ")"), controller.onItemTapped(mathParenIndex))

        controller.cycleMode() // back to PUNCTUATION
        assertEquals(")", controller.currentLabels()[parenIndex])

        controller.resetPairedStates()
        assertEquals("(", controller.currentLabels()[parenIndex])
    }
}
