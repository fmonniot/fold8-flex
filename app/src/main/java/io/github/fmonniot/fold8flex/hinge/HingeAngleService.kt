package io.github.fmonniot.fold8flex.hinge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.fmonniot.fold8flex.R
import io.github.fmonniot.fold8flex.debug.DebugActivity

/**
 * Foreground service that listens to the hinge angle sensor and decides, with hysteresis, whether
 * the device is in Flex posture. Results are published to [HingeStateRepository].
 *
 * For now it only reports state; entering/leaving Flex will later drive the split-screen window
 * controller and the bottom panel.
 */
class HingeAngleService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var hingeSensor: Sensor? = null
    private var gravitySensor: Sensor? = null
    private var gravityRegistered = false

    // Sensor callbacks and dwell re-checks run on this thread, so FlexDetector stays single-threaded.
    private lateinit var sensorThread: HandlerThread
    private lateinit var handler: Handler

    private val detector = FlexDetector()
    private val tabletopDetector = TabletopDetector()
    private var inFlex = false
    private var lastAngle: Float? = null

    private val dwellCheck = Runnable { lastAngle?.let { evaluate(it) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(SensorManager::class.java)
        hingeSensor = sensorManager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
        gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        sensorThread = HandlerThread("hinge-angle").apply { start() }
        handler = Handler(sensorThread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        createChannel()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(inFlex = inFlex, angle = lastAngle),
            // specialUse only exists from API 34; before that, 0 means "the manifest's type".
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )

        val sensor = hingeSensor
        if (sensor == null) {
            Log.w(TAG, "No TYPE_HINGE_ANGLE sensor on this device")
            HingeStateRepository.update { it.copy(serviceRunning = true, sensorAvailable = false) }
        } else {
            // Re-registering the same listener is a no-op, so repeated starts are safe.
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI, handler)
            HingeStateRepository.update { it.copy(serviceRunning = true, sensorAvailable = true) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        handler.removeCallbacksAndMessages(null)
        sensorThread.quitSafely()
        detector.reset()
        tabletopDetector.reset()
        HingeStateRepository.update { HingeState(sensorAvailable = it.sensorAvailable) }
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_HINGE_ANGLE -> {
                val angle = event.values[0]
                lastAngle = angle
                evaluate(angle)
            }
            Sensor.TYPE_GRAVITY -> {
                val g = GravityReading(event.values[0], event.values[1], event.values[2])
                tabletopDetector.onGravity(g)
                HingeStateRepository.update { it.copy(gravity = g, tabletop = tabletopDetector.tabletop) }
                updateFlex()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun evaluate(angle: Float) {
        handler.removeCallbacks(dwellCheck)
        val now = SystemClock.elapsedRealtime()
        detector.onAngle(angle, now)
        val halfOpen = detector.inFlex

        // The sensor only fires on change: if the user holds the phone still inside the band,
        // nothing would arrive to complete the dwell, so schedule a re-check ourselves.
        detector.pendingEnterAt?.let { at -> handler.postDelayed(dwellCheck, (at - now).coerceAtLeast(0)) }

        // Gravity is only needed (and only costs battery) while the hinge is half open.
        setGravityListening(halfOpen)
        HingeStateRepository.update { it.copy(angle = angle, hingeHalfOpen = halfOpen) }
        updateFlex()
    }

    private fun setGravityListening(on: Boolean) {
        val sensor = gravitySensor ?: return
        if (on == gravityRegistered) return
        if (on) {
            gravityRegistered =
                sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler)
        } else {
            sensorManager.unregisterListener(this, sensor)
            gravityRegistered = false
            tabletopDetector.reset()
            HingeStateRepository.update { it.copy(gravity = null, tabletop = false) }
        }
    }

    private fun updateFlex() {
        // Without a gravity sensor, fall back to the hinge alone.
        val tabletop = gravitySensor == null || tabletopDetector.tabletop
        val next = detector.inFlex && tabletop
        if (next == inFlex) {
            HingeStateRepository.update { it.copy(inFlex = next) }
            return
        }
        inFlex = next
        HingeStateRepository.update { it.copy(inFlex = next, transitions = it.transitions + 1) }
        Log.i(TAG, "Flex ${if (next) "ENTER" else "EXIT"} (hinge ${lastAngle}°)")
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(next, lastAngle))
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(inFlex: Boolean, angle: Float?): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, DebugActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, HingeAngleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = when {
            hingeSensor == null -> getString(R.string.notification_no_sensor)
            inFlex -> getString(R.string.notification_in_flex)
            else -> getString(R.string.notification_watching)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_hinge)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, getString(R.string.action_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val TAG = "HingeAngleService"
        private const val CHANNEL_ID = "hinge"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "io.github.fmonniot.fold8flex.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, HingeAngleService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HingeAngleService::class.java))
        }
    }
}
