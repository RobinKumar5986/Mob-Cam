package com.kgjr.mobcam.helpers;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

public class HueSliderDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float cornerRadius;

    public HueSliderDrawable(float cornerRadiusPx) {
        this.cornerRadius = cornerRadiusPx;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        rect.set(getBounds());
        if (rect.width() <= 0 || rect.height() <= 0) {
            return;
        }

        int[] colors = new int[13];
        for (int i = 0; i < colors.length; i++) {
            float hue = (i * 360f) / (colors.length - 1);
            colors[i] = Color.HSVToColor(new float[]{hue, 1f, 1f});
        }

        LinearGradient gradient = new LinearGradient(
                rect.left, rect.centerY(), rect.right, rect.centerY(),
                colors, null, Shader.TileMode.CLAMP);
        paint.setShader(gradient);
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    public static int colorForHue(int hueDegrees) {
        return Color.HSVToColor(new float[]{hueDegrees, 1f, 1f});
    }
}