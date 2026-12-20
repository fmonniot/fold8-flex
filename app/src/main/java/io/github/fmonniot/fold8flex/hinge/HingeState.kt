package io.github.fmonniot.fold8flex.hinge

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Snapshot of what [HingeAngleService] knows. */
data class HingeState(
    val serviceRunning: Boolean = false,
    /** False when the device has no TYPE_HINGE_ANGLE sensor. */
    val sensorAvailable: Boolean = true,
    /**
     * Latest hinge angle in degrees, or null before the first sample. On the Fold 8 this is
     * quantized to 0 / 90 / 180.
     */
    val angle: Float? = null,
    /** The hinge detector's verdict: the phone is half open. */
    val hingeHalfOpen: Boolean = false,
    /** Gravity says the hinge is horizontal (laptop / tabletop posture). Only tracked while half open. */
    val tabletop: Boolean = false,
    /** Latest gravity reading while half open, else null. */
    val gravity: GravityReading? = null,
    /** Flex posture: half open AND hinge horizontal. */
    val inFlex: Boolean = false,
    /** Number of Flex enter/exit transitions since the service started (handy for debugging). */
    val transitions: Int = 0,
)

/**
 * In-process bus between [HingeAngleService] and the UI. Later, the Flex panel and the window
 * controller will observe [state] too.
 */
object HingeStateRepository {
    private val _state = MutableStateFlow(HingeState())
    val state: StateFlow<HingeState> = _state.asStateFlow()

    internal fun update(transform: (HingeState) -> HingeState) {
        _state.update(transform)
    }
}
