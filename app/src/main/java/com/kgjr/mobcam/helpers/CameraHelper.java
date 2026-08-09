package com.kgjr.mobcam.helpers;

import android.content.Context;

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

    private final Context context;
    private final LifecycleOwner lifecycleOwner;
    private final PreviewView previewView;
    private final ExecutorService analysisExecutor;
    private final FrameAnalyzer frameAnalyzer;

    private ProcessCameraProvider cameraProvider;
    private boolean isCameraRunning = false;
    private int lensFacing = CameraSelector.LENS_FACING_BACK;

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

    private void bindPreview() {
        Preview preview = new Preview.Builder().build();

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