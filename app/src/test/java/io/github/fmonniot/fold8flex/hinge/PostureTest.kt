package io.github.fmonniot.fold8flex.hinge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostureTest {

    @Test
    fun `tilt and hinge estimate`() {
        assertEquals(0f, GravityReading(0f, 0f, 9.81f).tiltDegrees, 0.01f)
        assertEquals(90f, GravityReading(9.81f, 0f, 0f).hingeEstimateIfOtherHalfFlat, 0.01f)
        assertEquals(135f, GravityReading(6.94f, 0f, 6.94f).hingeEstimateIfOtherHalfFlat, 0.1f)
    }

    @Test
    fun `along hinge uses the chosen axis`() {
        val g = GravityReading(0f, 9.81f, 0f)
        assertEquals(1f, g.alongHinge(HingeAxis.Y), 0.001f)
        assertEquals(0f, g.alongHinge(HingeAxis.X), 0.001f)
    }

    @Test
    fun `tabletop with hysteresis`() {
        val d = TabletopDetector(HingeAxis.Y, enterBelow = 0.35f, exitAbove = 0.55f)
        assertFalse(d.onGravity(GravityReading(0f, 9.81f, 0f))) // book posture
        assertTrue(d.onGravity(GravityReading(7f, 1f, 6.8f))) // hinge level
        assertTrue(d.tabletop)
        assertFalse(d.onGravity(GravityReading(7f, 4.5f, 5f))) // 0.46: inside hysteresis
        assertTrue(d.tabletop)
        assertTrue(d.onGravity(GravityReading(5f, 7f, 4f))) // 0.73: exit
        assertFalse(d.tabletop)
    }
}
