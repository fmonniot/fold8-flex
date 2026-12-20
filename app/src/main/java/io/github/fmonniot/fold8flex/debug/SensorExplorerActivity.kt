package io.github.fmonniot.fold8flex.debug

import android.content.ClipData
import android.content.ClipboardManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import io.github.fmonniot.fold8flex.R

/**
 * Lists every sensor the device exposes, with live values, so we can find one that reports the
 * real hinge angle. On the Fold 8 the standard TYPE_HINGE_ANGLE sensor seems to only report
 * coarse postures (0 / 90 / 180), so we look for a vendor sensor (Samsung usually exposes extra
 * "hinge", "fold" or "angle" sensors) with finer values.
 *
 * "Copy report" puts the whole listing, including the min/max value seen for each sensor while the
 * screen was open, on the clipboard so it can be pasted back.
 */
class SensorExplorerActivity : ComponentActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private lateinit var candidatesText: TextView
    private lateinit var allText: TextView

    private val sensors = mutableListOf<Sensor>()
    private val stats = HashMap<Sensor, Stats>()
    private val registered = mutableSetOf<Sensor>()

    private val ui = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            render()
            ui.postDelayed(this, REFRESH_MS)
        }
    }

    private class Stats {
        var last: FloatArray? = null
        var min: FloatArray? = null
        var max: FloatArray? = null
        var count = 0L
        var lastAt = 0L
        /** Distinct values of values[0], to spot quantized sensors (capped). */
        val distinctFirst = linkedSetOf<Float>()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sensor_explorer)
        candidatesText = findViewById(R.id.candidates_text)
        allText = findViewById(R.id.all_text)
        findViewById<Button>(R.id.copy_button).setOnClickListener { copyReport() }
        findViewById<Button>(R.id.reset_button).setOnClickListener {
            stats.values.forEach { s ->
                s.min = null; s.max = null; s.count = 0; s.distinctFirst.clear()
            }
            render()
        }

        sensorManager = getSystemService(SensorManager::class.java)
        sensors += sensorManager.getSensorList(Sensor.TYPE_ALL)
            .sortedWith(compareByDescending<Sensor> { isCandidate(it) }.thenBy { it.type }.thenBy { it.name })
        sensors.forEach { stats[it] = Stats() }
    }

    override fun onResume() {
        super.onResume()
        for (s in sensors) {
            if (s.reportingMode == Sensor.REPORTING_MODE_ONE_SHOT) continue
            if (sensorManager.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)) registered += s
        }
        ui.post(refresh)
    }

    override fun onPause() {
        sensorManager.unregisterListener(this)
        registered.clear()
        ui.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val s = stats[event.sensor] ?: return
        val v = event.values.copyOf()
        s.last = v
        s.count++
        s.lastAt = SystemClock.elapsedRealtime()
        s.min = s.min?.let { m -> FloatArray(minOf(m.size, v.size)) { minOf(m[it], v[it]) } } ?: v.copyOf()
        s.max = s.max?.let { m -> FloatArray(minOf(m.size, v.size)) { maxOf(m[it], v[it]) } } ?: v.copyOf()
        if (v.isNotEmpty() && s.distinctFirst.size < MAX_DISTINCT) s.distinctFirst += v[0]
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun render() {
        val (candidates, others) = sensors.partition(::isCandidate)
        candidatesText.text = if (candidates.isEmpty()) {
            getString(R.string.explorer_no_candidates)
        } else {
            candidates.joinToString("\n\n") { describe(it, detailed = true) }
        }
        allText.text = others.joinToString("\n\n") { describe(it, detailed = false) }
    }

    private fun describe(sensor: Sensor, detailed: Boolean): String = buildString {
        val s = stats.getValue(sensor)
        appendLine("${sensor.name}  [${sensor.vendor}]")
        appendLine("type ${sensor.type} ${sensor.stringType}${if (sensor.isWakeUpSensor) " (wake-up)" else ""}")
        if (detailed) {
            appendLine("res ${sensor.resolution} · max ${sensor.maximumRange} · mode ${mode(sensor.reportingMode)}")
        }
        val now = SystemClock.elapsedRealtime()
        when {
            sensor !in registered && sensor.reportingMode == Sensor.REPORTING_MODE_ONE_SHOT ->
                append("one-shot, not listened to")
            sensor !in registered -> append("could not register")
            s.last == null -> append("no event yet")
            else -> {
                append("now ${fmt(s.last)}  (${s.count} events, ${(now - s.lastAt) / 1000}s ago)")
                if (detailed) {
                    appendLine()
                    appendLine("min ${fmt(s.min)}")
                    appendLine("max ${fmt(s.max)}")
                    append("distinct v0 (${s.distinctFirst.size}${if (s.distinctFirst.size >= MAX_DISTINCT) "+" else ""}): ")
                    append(s.distinctFirst.take(20).joinToString(" ") { "%.1f".format(it) })
                }
            }
        }
    }

    private fun copyReport() {
        val report = buildString {
            appendLine("Fold8 Flex sensor report")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}, ${Build.DISPLAY}")
            appendLine()
            sensors.forEach { appendLine(describe(it, detailed = true)); appendLine() }
        }
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Fold8 Flex sensor report", report))
        Toast.makeText(this, R.string.explorer_copied, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REFRESH_MS = 250L
        private const val MAX_DISTINCT = 200
        private val CANDIDATE = Regex("hinge|fold|angle|flip|flex|posture|hall|lid|cover|tent", RegexOption.IGNORE_CASE)

        fun isCandidate(s: Sensor): Boolean =
            s.type == Sensor.TYPE_HINGE_ANGLE ||
                CANDIDATE.containsMatchIn(s.name) ||
                CANDIDATE.containsMatchIn(s.stringType)

        private fun mode(m: Int) = when (m) {
            Sensor.REPORTING_MODE_CONTINUOUS -> "continuous"
            Sensor.REPORTING_MODE_ON_CHANGE -> "on-change"
            Sensor.REPORTING_MODE_ONE_SHOT -> "one-shot"
            Sensor.REPORTING_MODE_SPECIAL_TRIGGER -> "special"
            else -> m.toString()
        }

        private fun fmt(v: FloatArray?) =
            v?.joinToString(", ", "[", "]") { "%.2f".format(it) } ?: "—"
    }
}
