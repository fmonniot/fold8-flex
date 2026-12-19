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
    /** Latest hinge angle in degrees, or null before the first sample. */
    val angle: Float? = null,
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
