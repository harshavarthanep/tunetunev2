package com.h24creationz.tunetune;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Plays the current song while a phone call rings or is active (Settings → Keep playing during calls).
 * Android stops the player inside the app for every call, so for those minutes this small player takes over at the
 * same spot and hands the song back when the call ends. Everything here runs on the main thread.
 */
class TuneCallPlayer {
    interface Events { void on(String state, long positionMs, long durationMs); }

    private final Context c;
    private final Events events;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer mp;
    private boolean ready = false, want = false;
    private long startAt = 0;
    private float vol = 1f, speed = 1f;
    private final Runnable tick = new Runnable() {
        public void run() {
            if (mp == null || !ready) return;
            boolean on = false;
            try { on = mp.isPlaying(); } catch (Exception e) { }
            if (on) { tell("tick"); main.postDelayed(this, 1000); }
        }
    };

    TuneCallPlayer(Context c, Events events) { this.c = c; this.events = events; }

    void open(String url, long posMs, float volume, float rate, boolean start) {
        stop();
        if (url == null || url.length() == 0) { events.on("error", 0, 0); return; }
        want = start; startAt = Math.max(0, posMs); vol = clamp(volume); speed = rate > 0 ? rate : 1f;
        try {
            final MediaPlayer m = new MediaPlayer();
            mp = m;
            m.setWakeMode(c.getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            // “music”, without the “media” usage: Android silences media players during calls
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_UNKNOWN).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            m.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer x) {
                    if (mp != m) return;
                    ready = true;
                    try { m.setVolume(vol, vol); } catch (Exception e) { }
                    try { if (startAt > 0) m.seekTo((int) startAt); } catch (Exception e) { }
                    tell("ready");
                    if (want) resume();
                }
            });
            m.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer x) { if (mp == m && ready) { want = false; main.removeCallbacks(tick); tell("ended"); } }
            });
            m.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer x, int what, int extra) {
                    if (mp == m) { stop(); events.on("error", 0, 0); }
                    return true;
                }
            });
            m.setDataSource(url);
            m.prepareAsync();
        } catch (Exception e) {
            stop();
            events.on("error", 0, 0);
        }
    }

    void resume() {
        want = true;
        if (mp == null || !ready) return;
        try {
            mp.start();
            if (Build.VERSION.SDK_INT >= 23 && Math.abs(speed - 1f) > 0.01f) { try { mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(speed)); } catch (Exception e) { } }
            tell("playing");
            main.removeCallbacks(tick); main.postDelayed(tick, 1000);
        } catch (Exception e) { stop(); events.on("error", 0, 0); }
    }

    void pause() {
        want = false;
        main.removeCallbacks(tick);
        if (mp == null || !ready) return;
        try { if (mp.isPlaying()) mp.pause(); } catch (Exception e) { }
        tell("paused");
    }

    void seek(long ms) {
        if (mp == null) return;
        if (!ready) { startAt = Math.max(0, ms); return; }
        try { mp.seekTo((int) Math.max(0, ms)); } catch (Exception e) { }
        tell("seek");
    }

    void volume(float v) {
        vol = clamp(v);
        if (mp != null && ready) { try { mp.setVolume(vol, vol); } catch (Exception e) { } }
    }

    void stop() {
        main.removeCallbacks(tick);
        MediaPlayer m = mp;
        mp = null; ready = false; want = false;
        if (m != null) { try { m.reset(); } catch (Exception e) { } try { m.release(); } catch (Exception e) { } }
    }

    private void tell(String state) {
        long p = 0, d = 0;
        try { if (mp != null && ready) { p = mp.getCurrentPosition(); d = Math.max(0, mp.getDuration()); } } catch (Exception e) { }
        events.on(state, p, d);
    }

    private static float clamp(float v) { return v < 0f ? 0f : v > 1f ? 1f : v; }
}
