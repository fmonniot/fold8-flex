package io.github.fmonniot.fold8flex.hinge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlexDetectorTest {

    private val thresholds = FlexThresholds(
        enterMin = 75f, enterMax = 125f, exitBelow = 60f, exitAbove = 135f, enterDwellMillis = 300,
    )

    private fun enteredDetector() = FlexDetector(thresholds).apply {
        onAngle(100f, 0)
        onAngle(100f, 300)
        check(inFlex)
    }

    @Test
    fun `enters only after dwelling in the band`() {
        val d = FlexDetector(thresholds)
        assertFalse(d.onAngle(100f, 0))
        assertEquals(300L, d.pendingEnterAt)
        assertFalse(d.onAngle(101f, 299))
        assertTrue(d.onAngle(101f, 300))
        assertTrue(d.inFlex)
        assertNull(d.pendingEnterAt)
    }

    @Test
    fun `sweeping through the band while opening does not enter`() {
        val d = FlexDetector(thresholds)
        listOf(40f to 0L, 80f to 50L, 110f to 100L, 150f to 150L, 180f to 400L).forEach { (a, t) ->
            d.onAngle(a, t)
        }
        assertFalse(d.inFlex)
        assertNull(d.pendingEnterAt)
    }

    @Test
    fun `leaving the band restarts the dwell`() {
        val d = FlexDetector(thresholds)
        d.onAngle(100f, 0)
        d.onAngle(130f, 200) // outside enter band, not yet in flex
        d.onAngle(100f, 250)
        assertFalse(d.onAngle(100f, 400))
        assertTrue(d.onAngle(100f, 550))
    }

    @Test
    fun `hysteresis keeps flex between enter and exit thresholds`() {
        val d = enteredDetector()
        listOf(126f, 130f, 135f, 74f, 65f, 60f).forEach { assertFalse(d.onAngle(it, 1_000)) }
        assertTrue(d.inFlex)
    }

    @Test
    fun `exits when opened past the snap point`() {
        val d = enteredDetector()
        assertTrue(d.onAngle(140f, 1_000))
        assertFalse(d.inFlex)
    }

    @Test
    fun `exits when closed`() {
        val d = enteredDetector()
        assertTrue(d.onAngle(59f, 1_000))
        assertFalse(d.inFlex)
    }

    @Test
    fun `zero dwell enters immediately`() {
        val d = FlexDetector(thresholds.copy(enterDwellMillis = 0))
        assertTrue(d.onAngle(90f, 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects overlapping thresholds`() {
        FlexThresholds(enterMax = 140f, exitAbove = 135f)
    }
}
