package com.kgjr.mobcam.helpers;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageFormat;
import android.graphics.Paint;

import androidx.camera.core.ImageProxy;

import com.kgjr.mobcam.localDb.SettingSharePreference;

import java.nio.ByteBuffer;

public class ImageProcessor {

    public static Paint buildFilterPaint(int contrastProgress, int brightnessProgress, int saturationProgress,
                                         int iso, int wbPosition) {
        float contrast = contrastProgress / 100f;
        float brightness = brightnessProgress - 100f;
        float saturation = saturationProgress / 100f;

        float isoGain = 1f + ((iso - SettingSharePreference.MIN_ISO)
                / (float) (SettingSharePreference.MAX_ISO - SettingSharePreference.MIN_ISO)) * 0.4f;
        float scale = contrast * isoGain;

        float wbShift = (wbPosition - 50) / 50f;
        float redOffset = brightness + (wbShift * 35f);
        float greenOffset = brightness - (Math.abs(wbShift) * 8f);
        float blueOffset = brightness - (wbShift * 35f);

        ColorMatrix colorMatrix = new ColorMatrix(new float[]{
                scale, 0, 0, 0, redOffset,
                0, scale, 0, 0, greenOffset,
                0, 0, scale, 0, blueOffset,
                0, 0, 0, 1, 0
        });

        ColorMatrix saturationMatrix = new ColorMatrix();
        saturationMatrix.setSaturation(saturation);
        colorMatrix.postConcat(saturationMatrix);

        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(colorMatrix));
        return paint;
    }

    public static void applyManualControls(ImageProxy image, int contrastProgress, int brightnessProgress,
                                           int saturationProgress, int iso, int wbPosition) {
        if (image.getFormat() != ImageFormat.YUV_420_888 || image.getPlanes().length < 3) {
            return;
        }

        float contrast = contrastProgress / 100f;
        float brightness = brightnessProgress - 100f;
        float saturation = saturationProgress / 100f;

        float isoGain = 1f + ((iso - SettingSharePreference.MIN_ISO)
                / (float) (SettingSharePreference.MAX_ISO - SettingSharePreference.MIN_ISO)) * 0.4f;
        float scale = contrast * isoGain;

        float wbShift = (wbPosition - 50) / 50f;
        float uOffset = -wbShift * 20f;
        float vOffset = wbShift * 20f;

        ImageProxy.PlaneProxy yPlane = image.getPlanes()[0];
        ImageProxy.PlaneProxy uPlane = image.getPlanes()[1];
        ImageProxy.PlaneProxy vPlane = image.getPlanes()[2];

        adjustLumaPlane(yPlane, image.getWidth(), image.getHeight(), scale, brightness);
        adjustChromaPlane(uPlane, image.getWidth() / 2, image.getHeight() / 2, scale, saturation, uOffset);
        adjustChromaPlane(vPlane, image.getWidth() / 2, image.getHeight() / 2, scale, saturation, vOffset);
    }

    private static void adjustLumaPlane(ImageProxy.PlaneProxy plane, int width, int height,
                                        float scale, float offset) {
        ByteBuffer buffer = plane.getBuffer();
        if (buffer.isReadOnly()) {
            return;
        }
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();

        for (int row = 0; row < height; row++) {
            int rowStart = row * rowStride;
            for (int col = 0; col < width; col++) {
                int index = rowStart + col * pixelStride;
                if (index < 0 || index >= buffer.limit()) {
                    continue;
                }
                int y = buffer.get(index) & 0xFF;
                int adjusted = Math.round(y * scale + offset);
                buffer.put(index, (byte) clamp(adjusted));
            }
        }
    }

    private static void adjustChromaPlane(ImageProxy.PlaneProxy plane, int chromaWidth, int chromaHeight,
                                          float scale, float saturation, float offset) {
        ByteBuffer buffer = plane.getBuffer();
        if (buffer.isReadOnly()) {
            return;
        }
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();

        for (int row = 0; row < chromaHeight; row++) {
            int rowStart = row * rowStride;
            for (int col = 0; col < chromaWidth; col++) {
                int index = rowStart + col * pixelStride;
                if (index < 0 || index >= buffer.limit()) {
                    continue;
                }
                int c = buffer.get(index) & 0xFF;
                float scaled = (c - 128) * scale;
                float withOffset = scaled + offset;
                float saturated = withOffset * saturation;
                int adjusted = Math.round(saturated) + 128;
                buffer.put(index, (byte) clamp(adjusted));
            }
        }
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    public static ImageProxy applyHeadLock(ImageProxy image, boolean enabled) {
        return image;
    }

    public static ImageProxy applyBackgroundRemoval(ImageProxy image, boolean enabled, int chromaKeyColor) {
        return image;
    }

    public static ImageProxy applyBackgroundReplacement(ImageProxy image, boolean enabled,
                                                        BackgroundOption backgroundOption,
                                                        String customBackgroundUri) {
        return image;
    }

    public static ImageProxy applyBlur(ImageProxy image, boolean enabled, int intensity) {
        return image;
    }
}