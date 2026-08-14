package com.kgjr.mobcam.helpers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.annotation.Nullable;

import com.kgjr.mobcam.R;
import com.kgjr.mobcam.localDb.SettingSharePreference;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Builds the handshake payload the desktop needs before frames start flowing:
 * every setting as JSON, plus the selected background image as JPEG bytes.
 */
public class ConfigPayload {

    private static final String TAG = "ConfigPayload";
    private static final int BACKGROUND_JPEG_QUALITY = 90;
    private static final int BACKGROUND_MAX_DIMENSION = 1920;

    public final String helloJson;
    @Nullable
    public final byte[] backgroundJpeg;

    private ConfigPayload(String helloJson, @Nullable byte[] backgroundJpeg) {
        this.helloJson = helloJson;
        this.backgroundJpeg = backgroundJpeg;
    }

    /** Collects the current settings and background image into one payload. */
    public static ConfigPayload build(Context context, SettingSharePreference prefs,
                                      boolean usePc, int frameWidth, int frameHeight) {
        BackgroundOption option = prefs.getBackgroundOption();
        String customUri = prefs.getCustomBackgroundUri();

        byte[] background = null;
        if (usePc && prefs.isRemoveBackgroundEnabled() && option != null) {
            background = encodeBackground(context, option, customUri);
        }

        JSONObject json = settingsJson(prefs, usePc, frameWidth, frameHeight);
        try {
            json.put("hasBackground", background != null);
        } catch (JSONException ignored) {
        }
        return new ConfigPayload(json.toString(), background);
    }

    /** Serialises every setting using the key names the desktop expects. */
    public static JSONObject settingsJson(SettingSharePreference prefs, boolean usePc,
                                          int frameWidth, int frameHeight) {
        JSONObject json = new JSONObject();
        try {
            BackgroundOption option = prefs.getBackgroundOption();
            json.put("protocolVersion", FrameStreamer.PROTOCOL_VERSION);
            json.put("usePc", usePc);
            json.put("contrast", prefs.getContrast());
            json.put("brightness", prefs.getBrightness());
            json.put("saturation", prefs.getSaturation());
            json.put("iso", prefs.getIso());
            json.put("wbMode", prefs.getWbMode());
            json.put("wbPosition", prefs.getWbPosition());
            json.put("targetFps", prefs.getTargetFps());
            json.put("frontCamera", prefs.isFrontCamera());
            json.put("headLock", prefs.isHeadLockEnabled());
            json.put("removeBackground", prefs.isRemoveBackgroundEnabled());
            json.put("chromaColor", prefs.getChromaColor());
            json.put("backgroundOption", option != null ? option.name() : "");
            json.put("blurEnabled", prefs.isBlurEnabled());
            json.put("blurIntensity", prefs.getBlurIntensity());
            json.put("frameWidth", frameWidth);
            json.put("frameHeight", frameHeight);
            json.put("deviceModel", Build.MANUFACTURER + " " + Build.MODEL);
        } catch (JSONException e) {
            Log.e(TAG, "Failed to build settings JSON", e);
        }
        return json;
    }

    /** JSON for a single live setting change sent mid-stream. */
    public static String frameSizeJson(int frameWidth, int frameHeight) {
        JSONObject json = new JSONObject();
        try {
            json.put("frameWidth", frameWidth);
            json.put("frameHeight", frameHeight);
        } catch (JSONException ignored) {
        }
        return json.toString();
    }

    @Nullable
    private static byte[] encodeBackground(Context context, BackgroundOption option,
                                           @Nullable String customUri) {
        Bitmap raw = decodeBackground(context, option, customUri);
        if (raw == null) {
            return null;
        }

        Bitmap scaled = downscale(raw);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, BACKGROUND_JPEG_QUALITY, out);
        return out.toByteArray();
    }

    @Nullable
    private static Bitmap decodeBackground(Context context, BackgroundOption option,
                                           @Nullable String customUri) {
        try {
            if (option == BackgroundOption.CUSTOM) {
                if (customUri == null) {
                    return null;
                }
                try (InputStream in = context.getContentResolver()
                        .openInputStream(Uri.parse(customUri))) {
                    return BitmapFactory.decodeStream(in);
                }
            }
            if (option == BackgroundOption.BG1) {
                return BitmapFactory.decodeResource(context.getResources(), R.drawable.bg1);
            }
            if (option == BackgroundOption.BG2) {
                return BitmapFactory.decodeResource(context.getResources(), R.drawable.bg2);
            }
        } catch (IOException | SecurityException e) {
            Log.e(TAG, "Failed to load background image", e);
        }
        return null;
    }

    /** Caps the background size so the handshake stays small. */
    private static Bitmap downscale(Bitmap source) {
        int longest = Math.max(source.getWidth(), source.getHeight());
        if (longest <= BACKGROUND_MAX_DIMENSION) {
            return source;
        }
        float ratio = BACKGROUND_MAX_DIMENSION / (float) longest;
        int width = Math.round(source.getWidth() * ratio);
        int height = Math.round(source.getHeight() * ratio);
        return Bitmap.createScaledBitmap(source, width, height, true);
    }
}