package io.github.fmonniot.fold8flex.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the panel shows about the controlled session. */
data class MediaUiState(
    /** False until the notification listener is enabled: we can't see sessions without it. */
    val hasAccess: Boolean = false,
    val packageName: String? = null,
    val appLabel: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val art: Bitmap? = null,
    val isPlaying: Boolean = false,
    val duration: Long = 0,
    val position: Long = 0,
    val positionUpdateTime: Long = 0,
    val speed: Float = 1f,
    val canSeek: Boolean = false,
    val canSkipNext: Boolean = false,
    val canSkipPrevious: Boolean = false,
)

/**
 * Follows the active media sessions and keeps one [MediaController] selected (YouTube first, see
 * [selectSession]). Call [start]/[stop] with the UI's lifecycle; the transport methods act on the
 * selected session.
 */
class MediaSessionTracker(private val context: Context) {

    private val sessionManager = context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(MediaUiState())
    val state: StateFlow<MediaUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var started = false

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        select(list.orEmpty())
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = onControllerChanged()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    fun start() {
        if (started) return
        started = true
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { sessionManager.removeOnActiveSessionsChangedListener(sessionsListener) }
        setController(null)
    }

    /** Re-reads the session list, e.g. after the user granted notification access. */
    fun refresh() {
        if (!started) return
        if (!MediaListenerService.isEnabled(context)) {
            setController(null)
            _state.value = MediaUiState(hasAccess = false)
            return
        }
        val component = MediaListenerService.component(context)
        try {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            select(sessionManager.getActiveSessions(component))
        } catch (e: SecurityException) {
            // Listener enabled in settings but not yet bound by the system.
            Log.w(TAG, "No access to media sessions yet", e)
            setController(null)
            _state.value = MediaUiState(hasAccess = false)
        }
    }

    private fun select(controllers: List<MediaController>) {
        val index = selectSession(controllers.map { SessionInfo(it.packageName, it.isPlaying()) })
        val next = controllers.getOrNull(index)
        if (next?.sessionToken != controller?.sessionToken) setController(next)
        publish()
    }

    // A paused session that starts playing may now beat the selected one (e.g. YouTube resumes
    // while a podcast app is selected), so re-select on every playback change.
    private fun onControllerChanged() {
        if (!started) return
        runCatching {
            select(sessionManager.getActiveSessions(MediaListenerService.component(context)))
        }.onFailure { publish() }
    }

    private fun setController(next: MediaController?) {
        controller?.unregisterCallback(controllerCallback)
        controller = next
        next?.registerCallback(controllerCallback, handler)
    }

    private fun publish() {
        val c = controller
        if (c == null) {
            _state.value = MediaUiState(hasAccess = true)
            return
        }
        val meta = c.metadata
        val playback = c.playbackState
        val actions = playback?.actions ?: 0L
        val title = meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val subtitle = meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        _state.value = MediaUiState(
            hasAccess = true,
            packageName = c.packageName,
            appLabel = appLabel(c.packageName),
            title = title,
            subtitle = subtitle,
            art = art,
            isPlaying = c.isPlaying(),
            duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0,
            position = playback?.position ?: 0,
            positionUpdateTime = playback?.lastPositionUpdateTime ?: 0,
            speed = playback?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            // Some apps (YouTube included, at times) don't advertise ACTION_SEEK_TO but honor it.
            canSeek = actions and PlaybackState.ACTION_SEEK_TO != 0L ||
                (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0) > 0,
            canSkipNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canSkipPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
        )
    }

    private fun appLabel(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    fun playPause() {
        val c = controller ?: return
        if (c.isPlaying()) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() = controller?.transportControls?.skipToNext()
    fun previous() = controller?.transportControls?.skipToPrevious()

    fun seekTo(position: Long) = controller?.transportControls?.seekTo(position.coerceAtLeast(0))

    /** Jumps by [deltaMs] from the current, extrapolated position. */
    fun seekBy(deltaMs: Long) {
        val s = _state.value
        val now = android.os.SystemClock.elapsedRealtime()
        val pos = currentPosition(s.position, s.positionUpdateTime, s.speed, s.isPlaying, now, s.duration)
        val target = pos + deltaMs
        seekTo(if (s.duration > 0) target.coerceAtMost(s.duration) else target)
    }

    private fun MediaController.isPlaying(): Boolean = when (playbackState?.state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_FAST_FORWARDING,
        PlaybackState.STATE_REWINDING,
        -> true
        else -> false
    }

    companion object {
        private const val TAG = "MediaSessionTracker"
    }
}
