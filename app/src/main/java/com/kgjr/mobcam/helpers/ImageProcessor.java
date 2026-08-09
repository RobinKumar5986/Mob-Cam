package com.kgjr.mobcam.helpers;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;

import androidx.camera.core.ImageProxy;

import com.kgjr.mobcam.localDb.SettingSharePreference;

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