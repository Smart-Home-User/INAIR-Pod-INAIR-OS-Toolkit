package app.inairos.toolkit;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;

/**
 * Short sounds for Voice commands: listening has started (speak now), it worked, it didn't. At the Pod's media volume,
 * so they come from wherever its sound goes; off with the Voice commands page's "Play sounds" choice.
 */
final class VoiceCues {
    static final int LISTEN = 0, DONE = 1, FAIL = 2;

    private VoiceCues() {}

    static void play(Context context, int cue) {
        if (!VoiceCommandSettings.sounds(context)) return;
        ToneGenerator tone;
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
        } catch (RuntimeException unavailable) {
            return;
        }
        int type = cue == LISTEN ? ToneGenerator.TONE_PROP_BEEP
                : cue == DONE ? ToneGenerator.TONE_PROP_ACK : ToneGenerator.TONE_PROP_NACK;
        int ms = cue == LISTEN ? 120 : 220;
        try {
            tone.startTone(type, ms);
        } catch (RuntimeException ignored) {
        }
        new Handler(Looper.getMainLooper()).postDelayed(tone::release, ms + 300L);
    }
}
