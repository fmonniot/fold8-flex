package io.github.fmonniot.fold8flex.hinge

/**
 * Thresholds (in degrees, 0 = closed, 180 = flat) that decide when the device is in "Flex" posture.
 *
 * The Fold 8 hinge holds itself half-open up to roughly 135 degrees and snaps flat beyond that, so
 * the enter band stops well below the snap point and the exit thresholds sit outside the enter band
 * to give hysteresis: small wobbles around a threshold never toggle the state back and forth.
 *
 * ```
 *   0 ---- exitBelow ---- enterMin ======== enterMax ---- exitAbove ---- 135 (snap) ---- 180
 *              60             75     FLEX     125            135
 * ```
 *
 * @property enterMin enter Flex when the angle is at least this...
 * @property enterMax ...and at most this, for [enterDwellMillis].
 * @property exitBelow leave Flex once the angle drops below this (closing toward folded).
 * @property exitAbove leave Flex once the angle rises above this (opening toward flat).
 * @property enterDwellMillis how long the angle must stay in the enter band before entering, so that
 *   sweeping through the band while opening the phone does not trigger Flex.
 */
data class FlexThresholds(
    val enterMin: Float = 75f,
    val enterMax: Float = 125f,
    val exitBelow: Float = 60f,
    val exitAbove: Float = 135f,
    val enterDwellMillis: Long = 300L,
) {
    init {
        require(exitBelow < enterMin) { "exitBelow ($exitBelow) must be < enterMin ($enterMin)" }
        require(enterMin < enterMax) { "enterMin ($enterMin) must be < enterMax ($enterMax)" }
        require(enterMax < exitAbove) { "enterMax ($enterMax) must be < exitAbove ($exitAbove)" }
        require(enterDwellMillis >= 0) { "enterDwellMillis must be >= 0" }
    }
}

/**
 * Hysteresis state machine turning a stream of hinge angles into a Flex / not-Flex decision.
 *
 * Not thread-safe: feed it from a single thread (the sensor callback thread).
 */
class FlexDetector(val thresholds: FlexThresholds = FlexThresholds()) {

    var inFlex: Boolean = false
        private set

    /** Timestamp at which the angle entered the enter band, or null when it is outside. */
    private var bandEnteredAt: Long? = null

    /**
     * Feeds one hinge angle sample.
     *
     * @param angle hinge angle in degrees.
     * @param timestampMillis monotonic time of the sample, in milliseconds.
     * @return true if [inFlex] changed as a result of this sample.
     */
    fun onAngle(angle: Float, timestampMillis: Long): Boolean {
        val t = thresholds
        if (inFlex) {
            if (angle < t.exitBelow || angle > t.exitAbove) {
                inFlex = false
                bandEnteredAt = null
                return true
            }
            return false
        }

        if (angle < t.enterMin || angle > t.enterMax) {
            bandEnteredAt = null
            return false
        }

        val since = bandEnteredAt ?: timestampMillis.also { bandEnteredAt = it }
        if (timestampMillis - since >= t.enterDwellMillis) {
            inFlex = true
            return true
        }
        return false
    }

    /**
     * When the detector is waiting out [FlexThresholds.enterDwellMillis], the time at which it will
     * enter Flex if the angle stays in the band; null otherwise. The hinge sensor only reports on
     * change, so callers must re-feed the last angle at this time (see [HingeAngleService]).
     */
    val pendingEnterAt: Long?
        get() = if (inFlex) null else bandEnteredAt?.plus(thresholds.enterDwellMillis)

    /** Forgets all state, e.g. when the sensor is unregistered. */
    fun reset() {
        inFlex = false
        bandEnteredAt = null
    }
}
