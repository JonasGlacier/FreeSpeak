package com.freespeak.ime.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnterKeyCursorGestureTest {
    private val gesture = EnterKeyCursorGesture(touchSlop = 8f, stepDistance = 12f)

    @Test
    fun smallMovementStillAllowsOneClick() {
        gesture.start(100f, 100f)
        assertEquals(0, gesture.move(105f, 97f))
        assertTrue(gesture.finish())
        assertFalse(gesture.finish())
    }

    @Test
    fun draggingAccumulatesDistanceAndCanReverseWithoutClicking() {
        gesture.start(100f, 100f)
        assertEquals(1, gesture.move(109f, 101f))
        assertEquals(0, gesture.move(117f, 101f))
        assertEquals(2, gesture.move(132f, 102f))
        assertEquals(-2, gesture.move(108f, 102f))
        assertEquals(0, gesture.move(100f, 100f))
        assertFalse(gesture.finish())
    }

    @Test
    fun aQuickLeftDragIsRecognizedFromItsReleasePositionAlone() {
        gesture.start(100f, 100f)
        assertEquals(-3, gesture.move(68f, 99f))
        assertFalse(gesture.finish())
    }

    @Test
    fun verticalMovementDoesNotTurnIntoAClickOrCursorDrag() {
        gesture.start(100f, 100f)
        assertEquals(0, gesture.move(105f, 112f))
        assertEquals(0, gesture.move(130f, 115f))
        assertFalse(gesture.finish())
    }

    @Test
    fun cancellationStopsRemainingEventsButDoesNotAffectNextTap() {
        gesture.start(100f, 100f)
        assertEquals(1, gesture.move(110f, 100f))
        gesture.cancel()
        assertEquals(0, gesture.move(150f, 100f))
        assertFalse(gesture.finish())

        gesture.start(150f, 100f)
        assertTrue(gesture.finish())
    }
}
