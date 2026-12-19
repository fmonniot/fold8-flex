package io.github.fmonniot.fold8flex.media

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSelectionTest {
    private val yt = YOUTUBE_PACKAGE
    private val spotify = "com.spotify.music"
    private val podcasts = "com.podcasts"

    @Test fun emptyListSelectsNothing() = assertEquals(-1, selectSession(emptyList()))

    @Test fun playingYouTubeWinsOverOtherPlayingApps() = assertEquals(
        1, selectSession(listOf(SessionInfo(spotify, true), SessionInfo(yt, true))),
    )

    @Test fun anyPlayingSessionBeatsPausedYouTube() = assertEquals(
        1, selectSession(listOf(SessionInfo(yt, false), SessionInfo(spotify, true))),
    )

    @Test fun pausedYouTubeBeatsOtherPausedApps() = assertEquals(
        1, selectSession(listOf(SessionInfo(spotify, false), SessionInfo(yt, false))),
    )

    @Test fun fallsBackToMostRecentSession() = assertEquals(
        0, selectSession(listOf(SessionInfo(podcasts, false), SessionInfo(spotify, false))),
    )

    @Test fun positionAdvancesWhilePlaying() = assertEquals(
        12_000L, currentPosition(10_000, 1_000, 1f, true, now = 3_000, duration = 60_000),
    )

    @Test fun positionHonorsPlaybackSpeed() = assertEquals(
        13_000L, currentPosition(10_000, 1_000, 1.5f, true, now = 3_000, duration = 60_000),
    )

    @Test fun positionFrozenWhenPaused() = assertEquals(
        10_000L, currentPosition(10_000, 1_000, 1f, false, now = 9_000, duration = 60_000),
    )

    @Test fun positionClampedToDuration() = assertEquals(
        60_000L, currentPosition(59_000, 1_000, 1f, true, now = 10_000, duration = 60_000),
    )

    @Test fun unknownPositionIsZero() = assertEquals(
        0L, currentPosition(-1, 0, 1f, true, now = 5_000, duration = 0),
    )

    @Test fun formatsTimes() {
        assertEquals("0:00", formatTime(0))
        assertEquals("1:05", formatTime(65_000))
        assertEquals("1:02:03", formatTime(3_723_000))
    }
}
