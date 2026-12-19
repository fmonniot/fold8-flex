package io.github.fmonniot.fold8flex.panel

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.fmonniot.fold8flex.R
import io.github.fmonniot.fold8flex.media.MediaListenerService
import io.github.fmonniot.fold8flex.media.MediaSessionTracker
import io.github.fmonniot.fold8flex.media.MediaUiState
import io.github.fmonniot.fold8flex.media.currentPosition
import io.github.fmonniot.fold8flex.media.formatTime
import kotlinx.coroutines.launch

/**
 * The bottom half of Flex Mode: controls for the playing media session (YouTube first), plus
 * media volume and screen brightness. It has its own launcher entry and task so it can be paired
 * with YouTube in split screen by hand until the window controller does it automatically.
 */
class PanelActivity : ComponentActivity() {

    private lateinit var tracker: MediaSessionTracker
    private lateinit var system: SystemControls

    private lateinit var accessBanner: View
    private lateinit var art: ImageView
    private lateinit var appText: TextView
    private lateinit var titleText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var positionText: TextView
    private lateinit var durationText: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var playPause: ImageButton
    private lateinit var previous: ImageButton
    private lateinit var next: ImageButton
    private lateinit var volumeBar: SeekBar
    private lateinit var brightnessBar: SeekBar
    private lateinit var autoBrightness: CheckBox
    private lateinit var brightnessAccess: Button

    private val ticker = Handler(Looper.getMainLooper())
    private var userSeeking = false
    private var userSliding = false

    // Refreshes the extrapolated position and picks up volume/brightness changed elsewhere
    // (hardware keys, quick settings).
    private val tick = object : Runnable {
        override fun run() {
            renderPosition(tracker.state.value)
            if (!userSliding) renderSystem()
            ticker.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_panel)
        tracker = MediaSessionTracker(applicationContext)
        system = SystemControls(applicationContext)

        accessBanner = findViewById(R.id.access_banner)
        art = findViewById(R.id.art)
        appText = findViewById(R.id.app_text)
        titleText = findViewById(R.id.title_text)
        subtitleText = findViewById(R.id.subtitle_text)
        positionText = findViewById(R.id.position_text)
        durationText = findViewById(R.id.duration_text)
        seekBar = findViewById(R.id.seek_bar)
        playPause = findViewById(R.id.play_pause)
        previous = findViewById(R.id.previous)
        next = findViewById(R.id.next)
        volumeBar = findViewById(R.id.volume_bar)
        brightnessBar = findViewById(R.id.brightness_bar)
        autoBrightness = findViewById(R.id.auto_brightness)
        brightnessAccess = findViewById(R.id.brightness_access)

        findViewById<Button>(R.id.grant_access).setOnClickListener { openListenerSettings() }
        findViewById<Button>(R.id.app_info).setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            )
        }
        brightnessAccess.setOnClickListener { startActivity(system.writeSettingsIntent()) }

        playPause.setOnClickListener { tracker.playPause() }
        previous.setOnClickListener { tracker.previous() }
        next.setOnClickListener { tracker.next() }
        findViewById<ImageButton>(R.id.rewind).setOnClickListener { tracker.seekBy(-SKIP_MS) }
        findViewById<ImageButton>(R.id.forward).setOnClickListener { tracker.seekBy(SKIP_MS) }

        seekBar.setOnSeekBarChangeListener(object : SimpleSeekListener() {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) positionText.text = formatTime(progress.toLong())
            }
            override fun onStartTrackingTouch(bar: SeekBar) { userSeeking = true }
            override fun onStopTrackingTouch(bar: SeekBar) {
                userSeeking = false
                tracker.seekTo(bar.progress.toLong())
            }
        })

        volumeBar.max = system.maxVolume
        volumeBar.setOnSeekBarChangeListener(object : SimpleSeekListener() {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) system.setVolume(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) { userSliding = true }
            override fun onStopTrackingTouch(bar: SeekBar) { userSliding = false }
        })

        brightnessBar.max = SystemControls.MAX_BRIGHTNESS
        brightnessBar.setOnSeekBarChangeListener(object : SimpleSeekListener() {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && system.setBrightness(progress)) autoBrightness.isChecked = false
            }
            override fun onStartTrackingTouch(bar: SeekBar) { userSliding = true }
            override fun onStopTrackingTouch(bar: SeekBar) { userSliding = false }
        })
        autoBrightness.setOnClickListener { system.setAutoBrightness(autoBrightness.isChecked) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                tracker.state.collect(::render)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        tracker.start()
        ticker.post(tick)
    }

    override fun onResume() {
        super.onResume()
        // Back from the settings screens: access may have changed.
        tracker.refresh()
        renderSystem()
    }

    override fun onStop() {
        ticker.removeCallbacks(tick)
        tracker.stop()
        super.onStop()
    }

    private fun render(s: MediaUiState) {
        accessBanner.visibility = if (s.hasAccess) View.GONE else View.VISIBLE
        val hasSession = s.packageName != null
        appText.text = when {
            !s.hasAccess -> getString(R.string.panel_no_access_short)
            !hasSession -> getString(R.string.panel_no_session)
            else -> s.appLabel
        }
        titleText.text = s.title ?: if (hasSession) getString(R.string.panel_untitled) else ""
        subtitleText.text = s.subtitle.orEmpty()
        subtitleText.visibility = if (s.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (s.art != null) {
            art.setImageBitmap(s.art)
            art.visibility = View.VISIBLE
        } else {
            art.setImageDrawable(null)
            art.visibility = View.GONE
        }

        playPause.setImageResource(if (s.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        playPause.contentDescription =
            getString(if (s.isPlaying) R.string.panel_pause else R.string.panel_play)
        playPause.isEnabled = hasSession
        // Enable skip buttons even when unadvertised: some players accept the command anyway.
        next.isEnabled = hasSession
        previous.isEnabled = hasSession
        next.alpha = if (s.canSkipNext) 1f else 0.5f
        previous.alpha = if (s.canSkipPrevious) 1f else 0.5f

        seekBar.isEnabled = hasSession && s.canSeek && s.duration > 0
        seekBar.max = s.duration.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        durationText.text = if (s.duration > 0) formatTime(s.duration) else "--:--"
        renderPosition(s)
    }

    private fun renderPosition(s: MediaUiState) {
        if (userSeeking) return
        val pos = currentPosition(
            s.position, s.positionUpdateTime, s.speed, s.isPlaying,
            SystemClock.elapsedRealtime(), s.duration,
        )
        seekBar.progress = pos.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        positionText.text = if (s.packageName != null) formatTime(pos) else "--:--"
    }

    private fun renderSystem() {
        volumeBar.progress = system.volume
        val canWrite = system.canWriteBrightness()
        brightnessBar.isEnabled = canWrite
        autoBrightness.isEnabled = canWrite
        brightnessAccess.visibility = if (canWrite) View.GONE else View.VISIBLE
        brightnessBar.progress = system.brightness
        autoBrightness.isChecked = system.isAutoBrightness
    }

    private fun openListenerSettings() {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                MediaListenerService.component(this).flattenToString(),
            )
        runCatching { startActivity(detail) }
            .onFailure { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    private abstract class SimpleSeekListener : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) = Unit
        override fun onStartTrackingTouch(bar: SeekBar) = Unit
        override fun onStopTrackingTouch(bar: SeekBar) = Unit
    }

    companion object {
        private const val TICK_MS = 500L
        private const val SKIP_MS = 10_000L
    }
}
