package com.kgjr.mobcam.helpers;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.util.Range;

import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

public class CameraHelper {

    public interface FrameAnalyzer {
        void analyze(ImageProxy imageProxy);
    }

    public interface CameraStartListener {
        void onCameraStarted();
        void onCameraError(Exception e);
    }

    public static final int DEFAULT_MAX_FPS = 30;
    public static final int MIN_FPS = 15;

    private final Context context;
    private final LifecycleOwner lifecycleOwner;
    private final PreviewView previewView;
    private final ExecutorService analysisExecutor;
    private final FrameAnalyzer frameAnalyzer;

    private ProcessCameraProvider cameraProvider;
    private boolean isCameraRunning = false;
    private int lensFacing = CameraSelector.LENS_FACING_FRONT;
    private int targetFps = 0;

    public CameraHelper(Context context, LifecycleOwner lifecycleOwner, PreviewView previewView,
                        ExecutorService analysisExecutor, FrameAnalyzer frameAnalyzer) {
        this.context = context;
        this.lifecycleOwner = lifecycleOwner;
        this.previewView = previewView;
        this.analysisExecutor = analysisExecutor;
        this.frameAnalyzer = frameAnalyzer;
    }

    public void start(CameraStartListener listener) {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(context);

        cameraProviderFuture.addListener(() -> {
            try {
                cameraProvider = cameraProviderFuture.get();
                bindPreview();
                previewView.setVisibility(PreviewView.VISIBLE);
                isCameraRunning = true;
                if (listener != null) {
                    listener.onCameraStarted();
                }
            } catch (ExecutionException | InterruptedException e) {
                if (listener != null) {
                    listener.onCameraError(e);
                }
            }
        }, ContextCompat.getMainExecutor(context));
    }

    public void flip() {
        if (!isCameraRunning || cameraProvider == null) {
            return;
        }

        lensFacing = (lensFacing == CameraSelector.LENS_FACING_BACK)
                ? CameraSelector.LENS_FACING_FRONT
                : CameraSelector.LENS_FACING_BACK;

        bindPreview();
    }

    public void stop() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        isCameraRunning = false;
    }

    public boolean isRunning() {
        return isCameraRunning;
    }

    public void setTargetFps(int fps) {
        targetFps = fps;
        if (isCameraRunning && cameraProvider != null) {
            bindPreview();
        }
    }

    public int getMaxSupportedFps(boolean useFrontCamera) {
        CameraManager cameraManager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (cameraManager == null) {
            return DEFAULT_MAX_FPS;
        }

        int desiredFacing = useFrontCamera
                ? CameraCharacteristics.LENS_FACING_FRONT
                : CameraCharacteristics.LENS_FACING_BACK;

        int maxFps = 0;
        try {
            for (String cameraId : cameraManager.getCameraIdList()) {
                CameraCharacteristics characteristics = cameraManager.getCameraCharacteristics(cameraId);
                Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != desiredFacing) {
                    continue;
                }

                Range<Integer>[] ranges = characteristics.get(
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                if (ranges == null) {
                    continue;
                }

                for (Range<Integer> range : ranges) {
                    if (range.getUpper() > maxFps) {
                        maxFps = range.getUpper();
                    }
                }
            }
        } catch (CameraAccessException e) {
            e.printStackTrace();
        }

        return maxFps >= MIN_FPS ? maxFps : DEFAULT_MAX_FPS;
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private void bindPreview() {
        Preview.Builder previewBuilder = new Preview.Builder();

        if (targetFps > 0) {
            Camera2Interop.Extender<Preview> extender = new Camera2Interop.Extender<>(previewBuilder);
            extender.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    new Range<>(targetFps, targetFps));
        }

        Preview preview = previewBuilder.build();

        CameraSelector cameraSelector = new CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build();

        preview.setSurfaceProvider(previewView.getSurfaceProvider());

        ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();

        imageAnalysis.setAnalyzer(analysisExecutor, frameAnalyzer::analyze);

        cameraProvider.unbindAll();
        cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageAnalysis);
    }


    public boolean isFrontFacing() {
        return lensFacing == CameraSelector.LENS_FACING_FRONT;
    }
}