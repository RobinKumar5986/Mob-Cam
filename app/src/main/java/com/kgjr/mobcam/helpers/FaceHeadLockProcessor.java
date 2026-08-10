package com.kgjr.mobcam.helpers;

import android.graphics.Rect;

import androidx.annotation.Nullable;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class FaceHeadLockProcessor {

    private static final int MAX_MISSED_FRAMES = 8;

    private final FaceDetector faceDetector;
    private final AtomicBoolean detectionInProgress = new AtomicBoolean(false);

    private volatile Rect lastFaceRect;
    private int missedFrameCount = 0;

    public FaceHeadLockProcessor() {
        FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .build();
        faceDetector = FaceDetection.getClient(options);
    }

    public void detectAsync(byte[] nv21, int width, int height, int rotationDegrees) {
        if (!detectionInProgress.compareAndSet(false, true)) {
            return;
        }

        InputImage inputImage = InputImage.fromByteArray(nv21, width, height, rotationDegrees,
                InputImage.IMAGE_FORMAT_NV21);

        faceDetector.process(inputImage)
                .addOnSuccessListener(faces -> {
                    updateLockedFace(faces);
                    detectionInProgress.set(false);
                })
                .addOnFailureListener(e -> detectionInProgress.set(false));
    }

    private void updateLockedFace(List<Face> faces) {
        if (faces.isEmpty()) {
            registerMiss();
            return;
        }

        Rect previous = lastFaceRect;
        Face chosen = (previous == null)
                ? mostProminentFace(faces)
                : closestFaceTo(faces, previous);

        lastFaceRect = chosen.getBoundingBox();
        missedFrameCount = 0;
    }

    private void registerMiss() {
        missedFrameCount++;
        if (missedFrameCount >= MAX_MISSED_FRAMES) {
            lastFaceRect = null;
        }
    }

    private Face mostProminentFace(List<Face> faces) {
        Face largest = faces.get(0);
        int largestArea = area(largest.getBoundingBox());
        for (Face face : faces) {
            int faceArea = area(face.getBoundingBox());
            if (faceArea > largestArea) {
                largest = face;
                largestArea = faceArea;
            }
        }
        return largest;
    }

    private Face closestFaceTo(List<Face> faces, Rect previous) {
        float previousCx = previous.centerX();
        float previousCy = previous.centerY();

        Face closest = faces.get(0);
        double closestDistance = distance(closest.getBoundingBox(), previousCx, previousCy);

        for (Face face : faces) {
            double distance = distance(face.getBoundingBox(), previousCx, previousCy);
            if (distance < closestDistance) {
                closest = face;
                closestDistance = distance;
            }
        }
        return closest;
    }

    private double distance(Rect rect, float x, float y) {
        float dx = rect.centerX() - x;
        float dy = rect.centerY() - y;
        return Math.sqrt(dx * dx + dy * dy);
    }

    private int area(Rect rect) {
        return rect.width() * rect.height();
    }

    @Nullable
    public Rect getLastFaceRect() {
        return lastFaceRect;
    }

    public void reset() {
        lastFaceRect = null;
        missedFrameCount = 0;
    }

    public void close() {
        faceDetector.close();
    }
}