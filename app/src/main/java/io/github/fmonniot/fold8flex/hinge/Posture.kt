package io.github.fmonniot.fold8flex.hinge

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * What the gravity vector says about how the phone is held.
 *
 * On the Fold 8 the public TYPE_HINGE_ANGLE sensor is quantized to 0 / 90 / 180 (resolution 90),
 * and Samsung's fine-grained "Folding Angle" and second-half accelerometer sensors refuse
 * third-party listeners. So the hinge sensor only tells us "half open", and gravity (from the
 * accelerometer in one half) tells us the rest:
 *
 * - The hinge runs along one device axis ([HingeAxis], expected Y: the inner screen's natural
 *   orientation is book-style; the debug screen derives it from FoldingFeature to confirm). Gravity is perpendicular to the hinge when the hinge is horizontal, i.e. laptop / tabletop
 *   posture, which is what Flex Mode needs. In book posture gravity is mostly along Y.
 * - [tiltDegrees] is the angle between the sensor half's screen normal and straight up. If the
 *   *other* half rests flat on a table, the hinge angle is `180 - tilt`.
 */
/** Which device axis the hinge runs along (device frame = the inner screen's natural orientation). */
enum class HingeAxis { X, Y }

data class GravityReading(val x: Float, val y: Float, val z: Float) {
    val magnitude: Float get() = sqrt(x * x + y * y + z * z)

    /** |gravity along the hinge axis| / |gravity|: 0 when the hinge is level, 1 when upright. */
    fun alongHinge(axis: HingeAxis): Float {
        val m = magnitude
        if (m < 0.1f) return 1f
        return abs(if (axis == HingeAxis.Y) y else x) / m
    }

    val tiltDegrees: Float
        get() {
            val m = magnitude
            if (m < 0.1f) return Float.NaN
            return Math.toDegrees(acos((z / m).coerceIn(-1f, 1f).toDouble())).toFloat()
        }

    /** Hinge angle estimate, valid only if the other half lies flat on a horizontal surface. */
    val hingeEstimateIfOtherHalfFlat: Float get() = 180f - tiltDegrees
}

/**
 * Decides, with hysteresis, whether the hinge is horizontal (tabletop / laptop posture).
 *
 * @property enterBelow enter tabletop once [GravityReading.alongHinge] drops below this.
 * @property exitAbove leave tabletop once it rises above this.
 */
class TabletopDetector(
    val axis: HingeAxis = HingeAxis.Y,
    val enterBelow: Float = 0.35f,
    val exitAbove: Float = 0.55f,
) {
    init {
        require(enterBelow < exitAbove) { "enterBelow must be < exitAbove" }
    }

    var tabletop: Boolean = false
        private set

    /** @return true if [tabletop] changed. */
    fun onGravity(g: GravityReading): Boolean {
        val along = g.alongHinge(axis)
        val next = if (tabletop) along <= exitAbove else along < enterBelow
        if (next == tabletop) return false
        tabletop = next
        return true
    }

    fun reset() {
        tabletop = false
    }
}
