package io.github.fmonniot.fold8flex.panel

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings

/** Media volume and screen brightness, as the panel's sliders see them. */
class SystemControls(private val context: Context) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private val resolver = context.contentResolver

    val maxVolume: Int get() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val volume: Int get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    /** Last volume/brightness write and its outcome, for the diagnostics readout. */
    var lastWrite: String? = null
        private set

    fun setVolume(value: Int) {
        lastWrite = attempt("volume $value") {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, value.coerceIn(0, maxVolume), 0)
            "now $volume"
        }
    }

    private inline fun attempt(name: String, block: () -> String): String =
        try {
            "$name → ${block()}"
        } catch (e: Exception) {
            "$name FAILED: ${e.javaClass.simpleName}: ${e.message}"
        }

    /** Changing the system brightness needs the "Modify system settings" special access. */
    fun canWriteBrightness(): Boolean = Settings.System.canWrite(context)

    fun writeSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** System brightness, 0..[MAX_BRIGHTNESS]. */
    val brightness: Int
        get() = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, MAX_BRIGHTNESS / 2)

    val isAutoBrightness: Boolean
        get() = Settings.System.getInt(
            resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    /**
     * Sets the system brightness and switches adaptive brightness off, since with it on the slider
     * would be overridden right away. Returns false without the write-settings access.
     */
    fun setBrightness(value: Int): Boolean {
        if (!canWriteBrightness()) {
            lastWrite = "brightness $value: no Modify system settings access"
            return false
        }
        lastWrite = attempt("brightness $value") {
            Settings.System.putInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value.coerceIn(1, MAX_BRIGHTNESS))
            "reads back $brightness, auto=$isAutoBrightness"
        }
        return true
    }

    fun setAutoBrightness(auto: Boolean): Boolean {
        if (!canWriteBrightness()) return false
        lastWrite = attempt("adaptive brightness $auto") {
            Settings.System.putInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (auto) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            "reads back auto=$isAutoBrightness"
        }
        return true
    }

    companion object {
        const val MAX_BRIGHTNESS = 255
    }
}
