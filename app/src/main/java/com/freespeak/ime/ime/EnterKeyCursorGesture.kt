package com.freespeak.ime.ime

import kotlin.math.abs

/** Distinguishes a tap from a horizontal drag and converts drag distance to cursor steps. */
internal class EnterKeyCursorGesture(
    private val touchSlop: Float,
    private val stepDistance: Float,
) {
    private enum class State { IDLE, PRESSED, DRAGGING }

    private var state = State.IDLE
    private var downX = 0f
    private var downY = 0f
    private var stepX = 0f

    val isPressed: Boolean get() = state == State.PRESSED

    fun start(x: Float, y: Float) {
        downX = x
        downY = y
        state = State.PRESSED
    }

    /** Returns signed cursor steps: negative is left, positive is right. */
    fun move(x: Float, y: Float): Int {
        var firstStep = 0
        when (state) {
            State.IDLE -> return 0
            State.PRESSED -> {
                val dx = x - downX
                val dy = y - downY
                if (abs(dy) > touchSlop && abs(dy) >= abs(dx)) {
                    cancel()
                    return 0
                }
                if (abs(dx) <= touchSlop) return 0

                state = State.DRAGGING
                firstStep = if (dx > 0) 1 else -1
                stepX = downX + firstStep * touchSlop
            }
            State.DRAGGING -> Unit
        }

        val steps = ((x - stepX) / stepDistance).toInt()
        stepX += steps * stepDistance
        return firstStep + steps
    }

    fun finish(): Boolean {
        val click = isPressed
        cancel()
        return click
    }

    fun cancel() {
        state = State.IDLE
    }
}
