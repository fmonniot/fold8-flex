package io.github.fmonniot.fold8flex.debug

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.Surface
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import androidx.window.layout.WindowMetricsCalculator
import io.github.fmonniot.fold8flex.R
import io.github.fmonniot.fold8flex.hinge.FlexThresholds
import io.github.fmonniot.fold8flex.hinge.GravityReading
import io.github.fmonniot.fold8flex.hinge.HingeAxis
import io.github.fmonniot.fold8flex.hinge.HingeAngleService
import io.github.fmonniot.fold8flex.hinge.HingeState
import io.github.fmonniot.fold8flex.hinge.HingeStateRepository
import kotlinx.coroutines.launch

/**
 * Debug screen: live hinge angle and Flex decision from [HingeAngleService], plus what Jetpack
 * WindowManager reports about the fold (FoldingFeature state, orientation and bounds). This is how
 * we answer "does One UI on the Fold 8 still report HALF_OPENED?" and "where exactly is the hinge?".
 */
class DebugActivity : ComponentActivity(), SensorEventListener {

    private lateinit var serviceText: TextView
    private lateinit var angleText: TextView
    private lateinit var flexText: TextView
    private lateinit var thresholdsText: TextView
    private lateinit var foldText: TextView
    private lateinit var windowText: TextView
    private lateinit var toggleButton: Button
    private lateinit var postureText: TextView
    private lateinit var gravityText: TextView

    private lateinit var sensorManager: SensorManager
    private var gravity: GravityReading? = null
    /** Hinge axis in the device frame, derived from FoldingFeature + display rotation. */
    private var derivedAxis: HingeAxis? = null

    private var serviceRunning = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // The service runs either way; without the permission its notification is just hidden.
            HingeAngleService.start(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_debug)
        serviceText = findViewById(R.id.service_text)
        angleText = findViewById(R.id.angle_text)
        flexText = findViewById(R.id.flex_text)
        thresholdsText = findViewById(R.id.thresholds_text)
        foldText = findViewById(R.id.fold_text)
        windowText = findViewById(R.id.window_text)
        toggleButton = findViewById(R.id.toggle_button)
        postureText = findViewById(R.id.posture_text)
        gravityText = findViewById(R.id.gravity_text)
        sensorManager = getSystemService(SensorManager::class.java)

        thresholdsText.text = describe(FlexThresholds())
        findViewById<Button>(R.id.explorer_button).setOnClickListener {
            startActivity(Intent(this, SensorExplorerActivity::class.java))
        }
        toggleButton.setOnClickListener { if (serviceRunning) HingeAngleService.stop(this) else startService() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { HingeStateRepository.state.collect(::render) }
                launch {
                    WindowInfoTracker.getOrCreate(this@DebugActivity)
                        .windowLayoutInfo(this@DebugActivity)
                        .collect(::render)
                }
            }
        }

        if (savedInstanceState == null) startService()
    }

    override fun onResume() {
        super.onResume()
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensorManager.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        gravity = GravityReading(event.values[0], event.values[1], event.values[2])
        renderGravity()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun renderGravity() {
        val g = gravity ?: run { gravityText.text = "—"; return }
        gravityText.text = buildString {
            appendLine("x %6.2f  y %6.2f  z %6.2f".format(g.x, g.y, g.z))
            appendLine("along X: %.2f   along Y: %.2f   (0 = hinge level)".format(g.alongHinge(HingeAxis.X), g.alongHinge(HingeAxis.Y)))
            appendLine("tilt of sensor half: %.0f°".format(g.tiltDegrees))
            appendLine("hinge if other half flat: %.0f°".format(g.hingeEstimateIfOtherHalfFlat))
            append("hinge axis from FoldingFeature: ${derivedAxis ?: "unknown (needs a FoldingFeature)"}")
        }
    }

    private fun startService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            HingeAngleService.start(this)
        }
    }

    private fun render(state: HingeState) {
        serviceRunning = state.serviceRunning
        toggleButton.setText(if (state.serviceRunning) R.string.action_stop else R.string.action_start)
        serviceText.text = when {
            !state.serviceRunning -> getString(R.string.service_stopped)
            !state.sensorAvailable -> getString(R.string.service_no_sensor)
            else -> getString(R.string.service_running, state.transitions)
        }
        angleText.text = state.angle?.let { "%.1f°".format(it) } ?: "—"
        postureText.text = buildString {
            appendLine("hinge half open: ${state.hingeHalfOpen}")
            append("hinge horizontal (tabletop): ${state.tabletop}")
        }
        flexText.setText(if (state.inFlex) R.string.flex_on else R.string.flex_off)
        flexText.setTextColor(
            ContextCompat.getColor(this, if (state.inFlex) R.color.flex_on else R.color.flex_off)
        )
    }

    private fun render(info: WindowLayoutInfo) {
        val folds = info.displayFeatures.filterIsInstance<FoldingFeature>()
        derivedAxis = folds.firstOrNull()?.let { f ->
            @Suppress("DEPRECATION")
            val rotation = windowManager.defaultDisplay.rotation
            val sideways = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
            val verticalInWindow = f.orientation == FoldingFeature.Orientation.VERTICAL
            if (verticalInWindow != sideways) HingeAxis.Y else HingeAxis.X
        }
        renderGravity()
        foldText.text = if (folds.isEmpty()) {
            getString(R.string.no_folding_feature, info.displayFeatures.size)
        } else {
            folds.joinToString("\n\n") { f ->
                buildString {
                    appendLine("state:       ${f.state}")
                    appendLine("orientation: ${f.orientation}")
                    appendLine("occlusion:   ${f.occlusionType}")
                    appendLine("separating:  ${f.isSeparating}")
                    append("bounds:      ${f.bounds.toShortString()} (${f.bounds.width()}×${f.bounds.height()})")
                }
            }
        }

        val metrics = WindowMetricsCalculator.getOrCreate()
        val current = metrics.computeCurrentWindowMetrics(this).bounds
        val max = metrics.computeMaximumWindowMetrics(this).bounds
        windowText.text = buildString {
            appendLine("window:  ${current.describe()}")
            appendLine("max:     ${max.describe()}")
            append("density: ${resources.displayMetrics.density}")
        }
    }

    private fun Rect.describe() = "${toShortString()} (${width()}×${height()})"

    private fun describe(t: FlexThresholds) =
        "enter %.0f–%.0f° after %d ms · exit <%.0f° or >%.0f°"
            .format(t.enterMin, t.enterMax, t.enterDwellMillis, t.exitBelow, t.exitAbove)
}
