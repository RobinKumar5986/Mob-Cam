package com.kgjr.mobcam.localDb;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import com.kgjr.mobcam.helpers.AudioFormatOption;
import com.kgjr.mobcam.helpers.BackgroundOption;

public class SettingSharePreference {

    private static final String PREF_NAME = "mob_cam_settings";
    private static final String KEY_CONTRAST = "contrast";
    private static final String KEY_BRIGHTNESS = "brightness";
    private static final String KEY_SATURATION = "saturation";
    private static final String KEY_ISO = "iso";
    private static final String KEY_WB_MODE = "wb_mode";
    private static final String KEY_WB_POSITION = "wb_position";
    private static final String KEY_USE_FRONT_CAMERA = "use_front_camera";
    private static final String KEY_HEAD_LOCK = "head_lock";
    private static final String KEY_REMOVE_BACKGROUND = "remove_background";
    private static final String KEY_CHROMA_COLOR = "chroma_color";
    private static final String KEY_BACKGROUND_OPTION = "background_option";
    private static final String KEY_CUSTOM_BACKGROUND_URI = "custom_background_uri";
    private static final String KEY_BLUR_ENABLED = "blur_enabled";
    private static final String KEY_BLUR_INTENSITY = "blur_intensity";
    private static final String KEY_TARGET_FPS = "target_fps";
    private static final String KEY_USE_PC = "use_pc";
    private static final String KEY_MIC_ENABLED = "mic_enabled";
    private static final String KEY_AUDIO_FORMAT = "audio_format";

    public static final int DEFAULT_VALUE = 100;
    public static final int MIN_ISO = 100;
    public static final int MAX_ISO = 3200;
    public static final int DEFAULT_ISO = 400;
    public static final int DEFAULT_WB_POSITION = 50;
    public static final String WB_MODE_MANUAL = "MANUAL";
    public static final int DEFAULT_CHROMA_COLOR = Color.parseColor("#00B140");
    public static final int DEFAULT_BLUR_INTENSITY = 0;
    public static final int DEFAULT_FPS = 24;

    private final SharedPreferences preferences;

    public SettingSharePreference(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public int getContrast() {
        return preferences.getInt(KEY_CONTRAST, DEFAULT_VALUE);
    }

    public int getBrightness() {
        return preferences.getInt(KEY_BRIGHTNESS, DEFAULT_VALUE);
    }

    public int getSaturation() {
        return preferences.getInt(KEY_SATURATION, DEFAULT_VALUE);
    }

    public int getIso() {
        return preferences.getInt(KEY_ISO, DEFAULT_ISO);
    }

    public String getWbMode() {
        return preferences.getString(KEY_WB_MODE, WB_MODE_MANUAL);
    }

    public int getWbPosition() {
        return preferences.getInt(KEY_WB_POSITION, DEFAULT_WB_POSITION);
    }

    public boolean isFrontCamera() {
        return preferences.getBoolean(KEY_USE_FRONT_CAMERA, false);
    }

    public boolean isHeadLockEnabled() {
        return preferences.getBoolean(KEY_HEAD_LOCK, false);
    }

    public boolean isRemoveBackgroundEnabled() {
        return preferences.getBoolean(KEY_REMOVE_BACKGROUND, false);
    }

    public int getChromaColor() {
        return preferences.getInt(KEY_CHROMA_COLOR, DEFAULT_CHROMA_COLOR);
    }

    public BackgroundOption getBackgroundOption() {
        String name = preferences.getString(KEY_BACKGROUND_OPTION, BackgroundOption.BG1.name());
        if (name == null || name.isEmpty()) {
            return null;
        }
        return BackgroundOption.valueOf(name);
    }

    public String getCustomBackgroundUri() {
        return preferences.getString(KEY_CUSTOM_BACKGROUND_URI, null);
    }

    public boolean isBlurEnabled() {
        return preferences.getBoolean(KEY_BLUR_ENABLED, false);
    }

    public int getBlurIntensity() {
        return preferences.getInt(KEY_BLUR_INTENSITY, DEFAULT_BLUR_INTENSITY);
    }

    public int getTargetFps() {
        return preferences.getInt(KEY_TARGET_FPS, DEFAULT_FPS);
    }

    /** True when frame processing is delegated to the desktop application. */
    public boolean isUsePcEnabled() {
        return preferences.getBoolean(KEY_USE_PC, false);
    }

    /** True when the microphone should stream alongside the video. */
    public boolean isMicEnabled() {
        return preferences.getBoolean(KEY_MIC_ENABLED, false);
    }

    /** Capture format for the microphone stream. */
    public AudioFormatOption getAudioFormat() {
        return AudioFormatOption.fromName(
                preferences.getString(KEY_AUDIO_FORMAT, AudioFormatOption.VOICE_16K.name()));
    }

    /**
     * Writes every setting. Uses commit() rather than apply() so the values are
     * on disk before the caller navigates away or the process goes down.
     */
    public boolean save(int contrast, int brightness, int saturation, int iso, String wbMode, int wbPosition,
                        boolean headLockEnabled, boolean removeBackgroundEnabled, int chromaColor,
                        BackgroundOption backgroundOption, String customBackgroundUri,
                        boolean blurEnabled, int blurIntensity, int targetFps) {
        SharedPreferences.Editor editor = preferences.edit()
                .putInt(KEY_CONTRAST, contrast)
                .putInt(KEY_BRIGHTNESS, brightness)
                .putInt(KEY_SATURATION, saturation)
                .putInt(KEY_ISO, iso)
                .putString(KEY_WB_MODE, wbMode)
                .putInt(KEY_WB_POSITION, wbPosition)
                .putBoolean(KEY_HEAD_LOCK, headLockEnabled)
                .putBoolean(KEY_REMOVE_BACKGROUND, removeBackgroundEnabled)
                .putInt(KEY_CHROMA_COLOR, chromaColor)
                .putString(KEY_BACKGROUND_OPTION, backgroundOption != null ? backgroundOption.name() : "")
                .putBoolean(KEY_BLUR_ENABLED, blurEnabled)
                .putInt(KEY_BLUR_INTENSITY, blurIntensity)
                .putInt(KEY_TARGET_FPS, targetFps);

        if (customBackgroundUri != null) {
            editor.putString(KEY_CUSTOM_BACKGROUND_URI, customBackgroundUri);
        } else {
            editor.remove(KEY_CUSTOM_BACKGROUND_URI);
        }

        return editor.commit();
    }

    public void saveCameraFacing(boolean useFrontCamera) {
        preferences.edit()
                .putBoolean(KEY_USE_FRONT_CAMERA, useFrontCamera)
                .apply();
    }

    /** Persists the Use PC toggle so the mode survives app restarts. */
    public void saveUsePc(boolean usePc) {
        preferences.edit()
                .putBoolean(KEY_USE_PC, usePc)
                .commit();
    }

    /** Persists the mic toggle so the mode survives app restarts. */
    public void saveMicEnabled(boolean micEnabled) {
        preferences.edit()
                .putBoolean(KEY_MIC_ENABLED, micEnabled)
                .commit();
    }

    /** Persists the chosen microphone capture format. */
    public void saveAudioFormat(AudioFormatOption option) {
        preferences.edit()
                .putString(KEY_AUDIO_FORMAT,
                        (option != null ? option : AudioFormatOption.VOICE_16K).name())
                .commit();
    }
}