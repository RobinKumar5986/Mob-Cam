package com.kgjr.mobcam.helpers;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.ImageProxy;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * Fast path used when "Use PC" is on: turns a camera frame into an upright JPEG
 * with no effects applied, so the desktop does all the processing.
 *
 * Rotation is applied to the NV21 buffer directly. Going through a Bitmap would
 * mean compressing to JPEG, decoding it back, rotating and compressing again -
 * three codec passes per frame, which is what capped the frame rate before.
 */
public class RawFrameEncoder {

    public static final int DEFAULT_QUALITY = 85;
    public static final int NO_LIMIT = 0;

    /** Encodes a frame as an upright JPEG, optionally capped to maxDimension. */
    @Nullable
    public static byte[] encode(@NonNull ImageProxy image, int quality, int maxDimension) {
        int width = image.getWidth();
        int height = image.getHeight();
        int rotation = ((image.getImageInfo().getRotationDegrees() % 360) + 360) % 360;

        byte[] nv21 = toNv21(image);

        if (rotation != 0) {
            nv21 = rotateNv21(nv21, width, height, rotation);
            if (rotation == 90 || rotation == 270) {
                int swap = width;
                width = height;
                height = swap;
            }
        }

        if (maxDimension > NO_LIMIT && Math.max(width, height) > maxDimension) {
            return scaledJpeg(nv21, width, height, quality, maxDimension);
        }
        return compressYuv(nv21, width, height, quality);
    }

    /** Copies the three YUV planes into a single tightly packed NV21 buffer. */
    public static byte[] toNv21(@NonNull ImageProxy image) {
        ImageProxy.PlaneProxy[] planes = image.getPlanes();

        ByteBuffer yBuffer = planes[0].getBuffer();
        ByteBuffer uBuffer = planes[1].getBuffer();
        ByteBuffer vBuffer = planes[2].getBuffer();

        int ySize = yBuffer.remaining();
        int uSize = uBuffer.remaining();
        int vSize = vBuffer.remaining();

        byte[] nv21 = new byte[ySize + uSize + vSize];
        yBuffer.get(nv21, 0, ySize);
        vBuffer.get(nv21, ySize, vSize);
        uBuffer.get(nv21, ySize + vSize, uSize);
        return nv21;
    }

    /** Rotates an NV21 buffer by 90, 180 or 270 degrees clockwise. */
    public static byte[] rotateNv21(byte[] input, int width, int height, int rotation) {
        switch (rotation) {
            case 90:
                return rotate90(input, width, height);
            case 180:
                return rotate180(input, width, height);
            case 270:
                return rotate270(input, width, height);
            default:
                return input;
        }
    }

    private static byte[] rotate90(byte[] input, int width, int height) {
        int size = width * height;
        byte[] out = new byte[size + size / 2];

        int index = 0;
        for (int x = 0; x < width; x++) {
            for (int y = height - 1; y >= 0; y--) {
                out[index++] = input[y * width + x];
            }
        }

        index = size;
        for (int x = 0; x < width; x += 2) {
            for (int y = height / 2 - 1; y >= 0; y--) {
                int row = size + y * width;
                out[index++] = input[row + x];
                out[index++] = input[row + x + 1];
            }
        }
        return out;
    }

    private static byte[] rotate180(byte[] input, int width, int height) {
        int size = width * height;
        byte[] out = new byte[size + size / 2];

        int index = 0;
        for (int y = height - 1; y >= 0; y--) {
            for (int x = width - 1; x >= 0; x--) {
                out[index++] = input[y * width + x];
            }
        }

        index = size;
        for (int y = height / 2 - 1; y >= 0; y--) {
            for (int x = width - 2; x >= 0; x -= 2) {
                int row = size + y * width;
                out[index++] = input[row + x];
                out[index++] = input[row + x + 1];
            }
        }
        return out;
    }

    private static byte[] rotate270(byte[] input, int width, int height) {
        int size = width * height;
        byte[] out = new byte[size + size / 2];

        int index = 0;
        for (int x = width - 1; x >= 0; x--) {
            for (int y = 0; y < height; y++) {
                out[index++] = input[y * width + x];
            }
        }

        index = size;
        for (int x = width - 2; x >= 0; x -= 2) {
            for (int y = 0; y < height / 2; y++) {
                int row = size + y * width;
                out[index++] = input[row + x];
                out[index++] = input[row + x + 1];
            }
        }
        return out;
    }

    private static byte[] compressYuv(byte[] nv21, int width, int height, int quality) {
        YuvImage yuvImage = new YuvImage(nv21, ImageFormat.NV21, width, height, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        yuvImage.compressToJpeg(new Rect(0, 0, width, height), quality, out);
        return out.toByteArray();
    }

    /** Only used when a size cap is requested, since scaling needs a Bitmap. */
    @Nullable
    private static byte[] scaledJpeg(byte[] nv21, int width, int height, int quality,
                                     int maxDimension) {
        byte[] jpeg = compressYuv(nv21, width, height, Math.max(quality, 90));
        Bitmap bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (bitmap == null) {
            return jpeg;
        }

        float ratio = maxDimension / (float) Math.max(width, height);
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                Math.round(width * ratio), Math.round(height * ratio), true);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out);
        return out.toByteArray();
    }

    /** Rotates a Bitmap; kept for callers that already hold one. */
    public static Bitmap rotateBitmap(@NonNull Bitmap source, int rotation) {
        if (rotation % 360 == 0) {
            return source;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        return Bitmap.createBitmap(source, 0, 0,
                source.getWidth(), source.getHeight(), matrix, true);
    }
}