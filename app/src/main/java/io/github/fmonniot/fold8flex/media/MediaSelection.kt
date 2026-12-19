package io.github.fmonniot.fold8flex.media

/** The parts of a media session that matter to pick which one the panel controls. */
data class SessionInfo(val packageName: String, val isPlaying: Boolean)

const val YOUTUBE_PACKAGE = "com.google.android.youtube"

/**
 * Picks which session the panel should control, from [sessions] in the order MediaSessionManager
 * gives them (most recently active first):
 * 1. a playing session from a preferred app (YouTube),
 * 2. any playing session,
 * 3. a paused session from a preferred app,
 * 4. the most recent session.
 */
fun selectSession(
    sessions: List<SessionInfo>,
    preferred: Set<String> = setOf(YOUTUBE_PACKAGE),
): Int {
    if (sessions.isEmpty()) return -1
    sessions.indexOfFirst { it.isPlaying && it.packageName in preferred }.let { if (it >= 0) return it }
    sessions.indexOfFirst { it.isPlaying }.let { if (it >= 0) return it }
    sessions.indexOfFirst { it.packageName in preferred }.let { if (it >= 0) return it }
    return 0
}

/**
 * Where playback is now, extrapolated from the last position a session reported. Sessions only
 * update their position on state changes, so the panel has to advance it itself while playing.
 */
fun currentPosition(
    reportedPosition: Long,
    lastUpdateTime: Long,
    speed: Float,
    isPlaying: Boolean,
    now: Long,
    duration: Long,
): Long {
    if (reportedPosition < 0) return 0
    val position = if (isPlaying && lastUpdateTime > 0) {
        reportedPosition + ((now - lastUpdateTime).coerceAtLeast(0) * speed).toLong()
    } else {
        reportedPosition
    }
    return if (duration > 0) position.coerceIn(0, duration) else position.coerceAtLeast(0)
}

/** "1:05", "12:00", "1:02:03". */
fun formatTime(millis: Long): String {
    val total = (millis.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
