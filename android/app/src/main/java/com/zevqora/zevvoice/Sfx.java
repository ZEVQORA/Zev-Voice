package com.zevqora.zevvoice;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.SoundPool;
import java.io.IOException;

/** Key taps and voice cues from shared/sfx. Plays on the system-sound stream, so silent mode mutes it. */
final class Sfx {
    /** The start cue ends before the microphone opens, so it is never in the recording. */
    static final long START_MS = 150;
    private final SoundPool pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
    final int key, low, start, stop, ready;
    boolean on = true;

    Sfx(Context c) { key = load(c, "key"); low = load(c, "key_low"); start = load(c, "voice_start"); stop = load(c, "voice_stop"); ready = load(c, "voice_ready"); }
    private int load(Context c, String name) {
        try (AssetFileDescriptor f = c.getAssets().openFd("sfx/" + name + ".wav")) { return pool.load(f, 1); }
        catch (IOException e) { return 0; }
    }
    void play(int sound) { if (on && sound != 0) pool.play(sound, 1f, 1f, 1, 0, 1f); }
    void release() { pool.release(); }
}
