package org.kioskclock.nav;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/**
 * Soft interface sounds, synthesised once (no sound files): a short wooden tick for taps, a rising
 * or falling pair for switching something on or off, and a two-note chime when the clock needs you
 * (pairing). Quiet, on the media stream, so they follow the speaker volume.
 * Settings.Global kioskclock_ui_sounds = 0 turns them off; the chime still plays (it asks for you).
 */
final class Sound {
    static final String SETTING = "kioskclock_ui_sounds";
    private static final int RATE = 48000;
    private static final int TICK = 0, ON = 1, OFF = 2, CHIME = 3;
    private static final AudioTrack[] TRACKS = new AudioTrack[4];
    private static long lastTick;

    private Sound() { }

    static boolean enabled(Context c) {
        return !"0".equals(Settings.Global.getString(c.getContentResolver(), SETTING));
    }

    static void tick(Context c) {
        long now = SystemClock.uptimeMillis();
        if (now - lastTick < 60) return;   // a slider drag shouldn't buzz
        lastTick = now;
        if (enabled(c)) play(TICK);
    }

    static void toggle(Context c, boolean on) { if (enabled(c)) play(on ? ON : OFF); }

    static void chime(Context c) { play(CHIME); }

    private static synchronized void play(int which) {
        try {
            AudioTrack t = TRACKS[which];
            if (t == null) TRACKS[which] = t = build(which);
            if (t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) t.stop();
            t.reloadStaticData();
            t.play();
        } catch (RuntimeException e) {
            Log.w("KioskNav", "sound: " + e);
        }
    }

    private static AudioTrack build(int which) {
        short[] pcm;
        switch (which) {
            case TICK: pcm = tone(new double[]{1250}, 0.035, 0.006, 0.20); break;
            case ON: pcm = concat(tone(new double[]{740}, 0.06, 0.03, 0.16), tone(new double[]{1110}, 0.09, 0.04, 0.16)); break;
            case OFF: pcm = concat(tone(new double[]{1110}, 0.06, 0.03, 0.16), tone(new double[]{740}, 0.09, 0.04, 0.16)); break;
            default: pcm = concat(tone(new double[]{1047, 2094}, 0.16, 0.08, 0.22), tone(new double[]{1568, 3136}, 0.35, 0.14, 0.22)); break;
        }
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        t.write(pcm, 0, pcm.length);
        return t;
    }

    /** A note (fundamental + quieter overtones) with a 3 ms attack and an exponential fade. */
    private static short[] tone(double[] freqs, double seconds, double decay, double gain) {
        int n = (int) (RATE * seconds);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE, v = 0;
            for (int k = 0; k < freqs.length; k++) v += Math.sin(2 * Math.PI * freqs[k] * t) / (k * 3 + 1);
            double env = Math.min(1, t / 0.003) * Math.exp(-t / decay);
            out[i] = (short) (Math.max(-1, Math.min(1, v * env * gain)) * Short.MAX_VALUE);
        }
        return out;
    }

    private static short[] concat(short[] a, short[] b) {
        short[] o = new short[a.length + b.length];
        System.arraycopy(a, 0, o, 0, a.length);
        System.arraycopy(b, 0, o, a.length, b.length);
        return o;
    }
}
