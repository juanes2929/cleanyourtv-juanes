package com.gathin.tvhome;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.util.Log;

/** Plays res/raw/greeting.mp3 (custom_greeting, recorded beforehand) when the TV is switched on. */
final class VoiceGreeting {
    private static final String TAG = "VoiceGreeting";
    /** Boot sends both the service bind and a screen-on: one greeting for the two. */
    private static final long MIN_GAP_MS = 3_000L;
    private static long lastSaid = -MIN_GAP_MS;
    private static MediaPlayer player;

    private VoiceGreeting() {
    }

    static synchronized void say(Context context) {
        Context app = context.getApplicationContext();
        long now = SystemClock.elapsedRealtime();
        if (!app.getResources().getBoolean(R.bool.speak_greeting) || now - lastSaid < MIN_GAP_MS) return;
        lastSaid = now;
        stop();
        player = MediaPlayer.create(app, R.raw.greeting, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(), AudioManager.AUDIO_SESSION_ID_GENERATE);
        if (player == null) {
            Log.w(TAG, "the recording cannot be played");
            return;
        }
        player.setOnCompletionListener(mp -> {
            Log.i(TAG, "played");
            stop();
        });
        player.setOnErrorListener((mp, what, extra) -> {
            Log.w(TAG, "playback failed: " + what);
            stop();
            return true;
        });
        player.start();
        Log.i(TAG, "playing");
    }

    private static synchronized void stop() {
        if (player == null) return;
        player.release();
        player = null;
    }
}
