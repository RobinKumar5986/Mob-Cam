package com.kgjr.mobcam.helpers;

import android.media.AudioFormat;

/**
 * The audio capture formats offered on the mic button's long-press menu.
 *
 * 16 kHz mono is the default: it is what the voice-communication capture path
 * runs at natively, so no resampling happens anywhere in the chain.
 */
public enum AudioFormatOption {

    VOICE_16K("Voice - 16 kHz mono", 16000, 1),
    WIDE_44K("Wide - 44.1 kHz mono", 44100, 1),
    FULL_48K("Full - 48 kHz mono", 48000, 1),
    STEREO_48K("Stereo - 48 kHz", 48000, 2);

    public final String label;
    public final int sampleRate;
    public final int channelCount;

    AudioFormatOption(String label, int sampleRate, int channelCount) {
        this.label = label;
        this.sampleRate = sampleRate;
        this.channelCount = channelCount;
    }

    public int channelMask() {
        return channelCount == 2 ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
    }

    /** Bytes in one 20 ms chunk of this format at 16-bit depth. */
    public int chunkBytes() {
        return (sampleRate / 50) * channelCount * 2;
    }

    public static String[] labels() {
        AudioFormatOption[] values = values();
        String[] out = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = values[i].label;
        }
        return out;
    }

    /** Parses a stored name, falling back to the default rather than throwing. */
    public static AudioFormatOption fromName(String name) {
        if (name != null) {
            for (AudioFormatOption option : values()) {
                if (option.name().equals(name)) {
                    return option;
                }
            }
        }
        return VOICE_16K;
    }
}
