package com.kgjr.mobcam.helpers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.net.Uri;
import android.util.Log;

import androidx.camera.core.ImageProxy;

import com.kgjr.mobcam.R;
import com.kgjr.mobcam.localDb.SettingSharePreference;

import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.ByteBufferExtractor;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter;
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenterResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.List;

public class ImageProcessor {

    private static final float FACE_ZOOM_MARGIN = 2.5f;
    private static final float MIN_CROP_RATIO = 0.35f;
    private static final int JPEG_QUALITY = 100;
    private static final String SEGMENT_MODEL_FILE = "selfie_segmenter_landscape.tflite";

    // Owned here so callers never have to construct/track it themselves.
    private static final FaceHeadLockProcessor faceHeadLockProcessor = new FaceHeadLockProcessor();

    private static long lastFrameTimestampNanos = 0L;

    private static ImageProcessor instance;

    private final ImageSegmenter imageSegmenter;

    private Bitmap cachedBackground;
    private String cachedBackgroundKey;

    private ImageProcessor(Context context) throws IOException {
        try {
            BaseOptions baseOptions = BaseOptions.builder()
                    .setModelAssetPath(SEGMENT_MODEL_FILE)
                    .build();
            ImageSegmenter.ImageSegmenterOptions options = ImageSegmenter.ImageSegmenterOptions.builder()
                    .setBaseOptions(baseOptions)
                    .setRunningMode(RunningMode.IMAGE)
                    .setOutputConfidenceMasks(true)
                    .build();
            imageSegmenter = ImageSegmenter.createFromOptions(context, options);
        } catch (Exception e) {
            // This model ships with metadata for the MediaPipe Tasks ImageSegmenter API —
            // it was never meant to be loaded through a raw TFLite Interpreter, which is
            // why that path always failed on Convolution2DTransposeBias.
            throw new IOException("Failed to create ImageSegmenter", e);
        }
    }

    private static synchronized ImageProcessor getInstance(Context context) {
        if (instance == null) {
            try {
                instance = new ImageProcessor(context.getApplicationContext());
            } catch (IOException e) {
                Log.e("ImageProcessor", "Failed to load segmentation model", e);
            }
        }
        return instance;
    }

    /** Call from onDestroyView / lifecycle teardown to release the segmenter. */
    public static void releaseSegmenter() {
        if (instance != null && instance.imageSegmenter != null) {
            instance.imageSegmenter.close();
        }
        instance = null;
    }

    public static boolean shouldProcessFrame(int targetFps) {
        if (targetFps <= 0) {
            return true;
        }
        long now = System.nanoTime();
        long minIntervalNanos = 1_000_000_000L / targetFps;
        if (now - lastFrameTimestampNanos < minIntervalNanos) {
            return false;
        }
        lastFrameTimestampNanos = now;
        return true;
    }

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

    public static byte[] imageProxyToNv21(ImageProxy image) {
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

    /**
     * Single entry point for head-lock. Pulls width/height/rotation straight off the
     * ImageProxy so the SAME dimensions are used for face detection and for the zoom crop —
     * that's what keeps the face rect aligned with the frame regardless of device rotation.
     *
     * Detection is async (ML Kit can't return in time for this exact frame), so this reuses
     * the most recently locked face rect until a fresh detection lands. That's an inherent
     * one-detection-cycle lag, not a bug — FaceHeadLockProcessor already smooths over brief
     * missed detections via MAX_MISSED_FRAMES.
     */
    public static Bitmap applyHeadLock(ImageProxy image, boolean headLockEnabled) {
        int width = image.getWidth();
        int height = image.getHeight();
        int rotationDegrees = image.getImageInfo().getRotationDegrees();

        byte[] nv21 = imageProxyToNv21(image);
        Bitmap upright = nv21ToUprightBitmap(nv21, width, height, rotationDegrees);

        if (!headLockEnabled) {
            faceHeadLockProcessor.reset();
            return upright;
        }

        // Fire-and-forget: updates lastFaceRect for this call (or a future one) without
        // blocking the frame pipeline.
        faceHeadLockProcessor.detectAsync(nv21, width, height, rotationDegrees);

        Rect faceRect = faceHeadLockProcessor.getLastFaceRect();
        if (upright == null || faceRect == null) {
            return upright;
        }
        return zoomToFace(upright, faceRect);
    }

    /** Call when the camera restarts, flips, or head-lock is toggled off from settings. */
    public static void resetHeadLock() {
        faceHeadLockProcessor.reset();
    }

    /** Call from onDestroyView / lifecycle teardown to release the ML Kit detector. */
    public static void releaseHeadLock() {
        faceHeadLockProcessor.close();
    }

    private static Bitmap nv21ToUprightBitmap(byte[] nv21, int width, int height, int rotationDegrees) {
        YuvImage yuvImage = new YuvImage(nv21, ImageFormat.NV21, width, height, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        yuvImage.compressToJpeg(new Rect(0, 0, width, height), 100, out);
        byte[] jpegBytes = out.toByteArray();

        Bitmap bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
        if (bitmap == null || rotationDegrees == 0) {
            return bitmap;
        }

        Matrix matrix = new Matrix();
        matrix.postRotate(rotationDegrees);
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
    }

    private static Bitmap zoomToFace(Bitmap upright, Rect faceRect) {
        int frameWidth = upright.getWidth();
        int frameHeight = upright.getHeight();

        float cropWidth = faceRect.width() * FACE_ZOOM_MARGIN;
        float cropHeight = cropWidth * (frameHeight / (float) frameWidth);

        float minCropWidth = frameWidth * MIN_CROP_RATIO;
        if (cropWidth < minCropWidth) {
            cropWidth = minCropWidth;
            cropHeight = cropWidth * (frameHeight / (float) frameWidth);
        }
        if (cropWidth > frameWidth) {
            cropWidth = frameWidth;
            cropHeight = frameHeight;
        }
        if (cropHeight > frameHeight) {
            cropHeight = frameHeight;
            cropWidth = cropHeight * (frameWidth / (float) frameHeight);
        }

        float centerX = faceRect.centerX();
        float centerY = faceRect.centerY();

        float cropLeft = clampFloat(centerX - cropWidth / 2f, 0, frameWidth - cropWidth);
        float cropTop = clampFloat(centerY - cropHeight / 2f, 0, frameHeight - cropHeight);

        int cropX = Math.round(cropLeft);
        int cropY = Math.round(cropTop);
        int cropW = Math.round(cropWidth);
        int cropH = Math.round(cropHeight);
        if (cropX + cropW > frameWidth) {
            cropW = frameWidth - cropX;
        }
        if (cropY + cropH > frameHeight) {
            cropH = frameHeight - cropY;
        }

        // Same width/height in == same width/height out, so the rest of the pipeline
        // (and the streamed frame size) never has to know head-lock ran at all.
        Bitmap cropped = Bitmap.createBitmap(upright, cropX, cropY, cropW, cropH);
        return Bitmap.createScaledBitmap(cropped, frameWidth, frameHeight, true);
    }

    private static float clampFloat(float value, float min, float max) {
        if (max < min) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Runs selfie segmentation and composites the foreground over either the chosen
     * background image (backgroundOption != null) or the flat chromaColor — never both,
     * to keep this to one blend pass per frame.
     */
    public static Bitmap applyBackgroundReplacement(Context context, Bitmap image, boolean enabled,
                                                    BackgroundOption backgroundOption,
                                                    String customBackgroundUri, int chromaColor) {
        if (!enabled || image == null) {
            return image;
        }

        ImageProcessor processor = getInstance(context);
        if (processor == null) {
            return image;
        }
        return processor.runBackgroundReplacement(context, image, backgroundOption, customBackgroundUri, chromaColor);
    }

    private Bitmap runBackgroundReplacement(Context context, Bitmap image, BackgroundOption backgroundOption,
                                            String customBackgroundUri, int chromaColor) {
        try (MPImage mpImage = new BitmapImageBuilder(image).build()) {
            int width = image.getWidth();
            int height = image.getHeight();

            ImageSegmenterResult result = imageSegmenter.segment(mpImage);
            List<MPImage> confidenceMasks = result.confidenceMasks().isPresent()
                    ? result.confidenceMasks().get() : null;
            if (confidenceMasks == null || confidenceMasks.isEmpty()) {
                return image;
            }

            try (MPImage maskImage = confidenceMasks.get(0)) {
                int maskWidth = maskImage.getWidth();
                int maskHeight = maskImage.getHeight();
                FloatBuffer mask = ByteBufferExtractor.extract(maskImage)
                        .order(ByteOrder.nativeOrder())
                        .asFloatBuffer();

                int[] fgPixels = new int[width * height];
                image.getPixels(fgPixels, 0, width, 0, 0, width, height);

                if (backgroundOption == null) {
                    for (int y = 0; y < height; y++) {
                        int maskY = Math.min(maskHeight - 1, y * maskHeight / height);
                        int rowOffset = maskY * maskWidth;
                        for (int x = 0; x < width; x++) {
                            int maskX = Math.min(maskWidth - 1, x * maskWidth / width);
                            float confidence = mask.get(rowOffset + maskX);
                            int index = y * width + x;
                            fgPixels[index] = blend(fgPixels[index], chromaColor, confidence);
                        }
                    }
                } else {
                    Bitmap background = resolveBackgroundBitmap(context, backgroundOption, customBackgroundUri, width, height);
                    if (background == null) {
                        return image;
                    }
                    int[] bgPixels = new int[width * height];
                    background.getPixels(bgPixels, 0, width, 0, 0, width, height);

                    for (int y = 0; y < height; y++) {
                        int maskY = Math.min(maskHeight - 1, y * maskHeight / height);
                        int rowOffset = maskY * maskWidth;
                        for (int x = 0; x < width; x++) {
                            int maskX = Math.min(maskWidth - 1, x * maskWidth / width);
                            float confidence = mask.get(rowOffset + maskX);
                            int index = y * width + x;
                            fgPixels[index] = blend(fgPixels[index], bgPixels[index], confidence);
                        }
                    }
                }

                Bitmap output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                output.setPixels(fgPixels, 0, width, 0, 0, width, height);
                return output;
            }
        } catch (Exception e) {
            Log.e("ImageProcessor", "Segmentation failed, returning original frame", e);
            return image;
        }
    }

    private static int blend(int fg, int bg, float alpha) {
        alpha = Math.max(0f, Math.min(1f, alpha));
        int fr = (fg >> 16) & 0xFF, fgG = (fg >> 8) & 0xFF, fb = fg & 0xFF;
        int br = (bg >> 16) & 0xFF, bgG = (bg >> 8) & 0xFF, bb = bg & 0xFF;
        int r = Math.round(fr * alpha + br * (1 - alpha));
        int g = Math.round(fgG * alpha + bgG * (1 - alpha));
        int b = Math.round(fb * alpha + bb * (1 - alpha));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private Bitmap resolveBackgroundBitmap(Context context, BackgroundOption option, String customUri,
                                           int targetWidth, int targetHeight) {
        String key = option + "|" + customUri + "|" + targetWidth + "x" + targetHeight;
        if (key.equals(cachedBackgroundKey) && cachedBackground != null) {
            return cachedBackground;
        }

        Bitmap raw = null;
        try {
            if (option == BackgroundOption.CUSTOM && customUri != null) {
                try (InputStream in = context.getContentResolver().openInputStream(Uri.parse(customUri))) {
                    raw = BitmapFactory.decodeStream(in);
                }
            } else if (option == BackgroundOption.BG1) {
                raw = BitmapFactory.decodeResource(context.getResources(), R.drawable.bg1);
            } else if (option == BackgroundOption.BG2) {
                raw = BitmapFactory.decodeResource(context.getResources(), R.drawable.bg2);
            }
        } catch (IOException e) {
            Log.e("ImageProcessor", "Failed to load background", e);
        }
        if (raw == null) {
            return null;
        }

        Bitmap scaled = scaleAndCropToFill(raw, targetWidth, targetHeight);
        cachedBackground = scaled;
        cachedBackgroundKey = key;
        return scaled;
    }

    private static Bitmap scaleAndCropToFill(Bitmap src, int targetWidth, int targetHeight) {
        float srcRatio = src.getWidth() / (float) src.getHeight();
        float targetRatio = targetWidth / (float) targetHeight;

        int cropWidth, cropHeight;
        if (srcRatio > targetRatio) {
            cropHeight = src.getHeight();
            cropWidth = Math.round(cropHeight * targetRatio);
        } else {
            cropWidth = src.getWidth();
            cropHeight = Math.round(cropWidth / targetRatio);
        }
        int cropX = (src.getWidth() - cropWidth) / 2;
        int cropY = (src.getHeight() - cropHeight) / 2;

        Bitmap cropped = Bitmap.createBitmap(src, cropX, cropY, cropWidth, cropHeight);
        return Bitmap.createScaledBitmap(cropped, targetWidth, targetHeight, true);
    }

    public static Bitmap applyBlur(Bitmap image, boolean enabled, int intensity) {
        return image;
    }

    /** Converts the final Bitmap back to JPEG bytes for FrameStreamer to send. */
    public static byte[] bitmapToJpeg(Bitmap bitmap) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
        return out.toByteArray();
    }
}