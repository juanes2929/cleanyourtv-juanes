package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.session.PlaybackState;
import android.view.KeyEvent;

import org.junit.Test;

public class NowPlayingTest {
    @Test
    public void changingSongsStillCountsAsPlaying() {
        assertTrue(NowPlaying.playing(PlaybackState.STATE_PLAYING));
        assertTrue(NowPlaying.playing(PlaybackState.STATE_BUFFERING));
        assertTrue(NowPlaying.playing(PlaybackState.STATE_SKIPPING_TO_NEXT));
        assertFalse(NowPlaying.playing(PlaybackState.STATE_PAUSED));
        assertFalse(NowPlaying.playing(PlaybackState.STATE_STOPPED));
        assertFalse(NowPlaying.playing(PlaybackState.STATE_NONE));
    }

    @Test
    public void onlyMusicKeysLeaveTheScreensaverUp() {
        assertTrue(NowPlaying.staysAsleep(KeyEvent.KEYCODE_DPAD_CENTER));
        assertTrue(NowPlaying.staysAsleep(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue(NowPlaying.staysAsleep(KeyEvent.KEYCODE_VOLUME_UP));
        assertFalse(NowPlaying.staysAsleep(KeyEvent.KEYCODE_BACK));
        assertFalse(NowPlaying.staysAsleep(KeyEvent.KEYCODE_HOME));
        assertFalse(NowPlaying.staysAsleep(KeyEvent.KEYCODE_MENU));
    }

    @Test
    public void aPausedSongStaysForHalfAnHour() {
        long paused = 5_000L;
        assertTrue(NowPlaying.pausedLately(PlaybackState.STATE_PAUSED, paused, paused));
        assertTrue(NowPlaying.pausedLately(PlaybackState.STATE_PAUSED, paused, paused + NowPlaying.PAUSED_FOR_MS - 1));
        assertFalse(NowPlaying.pausedLately(PlaybackState.STATE_PAUSED, paused, paused + NowPlaying.PAUSED_FOR_MS));
        assertFalse(NowPlaying.pausedLately(PlaybackState.STATE_STOPPED, paused, paused));
    }
}