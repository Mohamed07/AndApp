package com.eshara.gestures;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

/** Short synthesised effects, so the app needs no sound files. A sound problem never stops the game. */
final class GameSounds {
    private static final int RATE = 22050;
    private final AudioTrack[] pops = new AudioTrack[6];
    private AudioTrack bomb;

    GameSounds() {
        try {
            for (int i = 0; i < pops.length; i++) pops[i] = make(420 + 90 * i, 900 + 160 * i, 0.09f);
            bomb = make(170, 45, 0.35f);
        } catch (RuntimeException e) {
            Log.w("GameSounds", "no sound", e);
        }
    }

    void pop(int combo) { play(pops[Math.min(pops.length - 1, combo / 2)]); }

    void bomb() { play(bomb); }

    private static AudioTrack make(float from, float to, float seconds) {
        short[] pcm = new short[(int) (RATE * seconds)];
        double phase = 0;
        for (int i = 0; i < pcm.length; i++) {
            float k = (float) i / pcm.length;
            phase += 2 * Math.PI * (from + (to - from) * k) / RATE;
            pcm[i] = (short) (Math.sin(phase) * (1 - k) * 14000);
        }
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        t.write(pcm, 0, pcm.length);
        return t;
    }

    private static void play(AudioTrack t) {
        if (t == null) return;
        try {
            t.stop();
            t.reloadStaticData();
            t.play();
        } catch (IllegalStateException e) {
            Log.w("GameSounds", "play", e);
        }
    }

    void release() {
        for (AudioTrack t : pops) if (t != null) t.release();
        if (bomb != null) bomb.release();
    }
}
