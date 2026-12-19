package io.github.fmonniot.fold8flex.debug

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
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
import io.github.fmonniot.fold8flex.hinge.HingeAngleService
import io.github.fmonniot.fold8flex.hinge.HingeState
import io.github.fmonniot.fold8flex.hinge.HingeStateRepository
import io.github.fmonniot.fold8flex.panel.PanelActivity
import kotlinx.coroutines.launch

/**
 * Debug screen: live hinge angle and Flex decision from [HingeAngleService], plus what Jetpack
 * WindowManager reports about the fold (FoldingFeature state, orientation and bounds). This is how
 * we answer "does One UI on the Fold 8 still report HALF_OPENED?" and "where exactly is the hinge?".
 */
class DebugActivity : ComponentActivity() {

    private lateinit var serviceText: TextView
    private lateinit var angleText: TextView
    private lateinit var flexText: TextView
    private lateinit var thresholdsText: TextView
    private lateinit var foldText: TextView
    private lateinit var windowText: TextView
    private lateinit var toggleButton: Button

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

        thresholdsText.text = describe(FlexThresholds())
        findViewById<Button>(R.id.panel_button).setOnClickListener {
            startActivity(Intent(this, PanelActivity::class.java))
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
        flexText.setText(if (state.inFlex) R.string.flex_on else R.string.flex_off)
        flexText.setTextColor(
            ContextCompat.getColor(this, if (state.inFlex) R.color.flex_on else R.color.flex_off)
        )
    }

    private fun render(info: WindowLayoutInfo) {
        val folds = info.displayFeatures.filterIsInstance<FoldingFeature>()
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
