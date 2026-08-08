package com.kgjr.mobcam.fragmets;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;

import com.google.common.util.concurrent.ListenableFuture;
import com.kgjr.mobcam.R;
import com.kgjr.mobcam.streaming.FrameStreamer;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MobCamFragment extends Fragment {

    private static final int CAMERA_REQUEST_CODE = 100;

    private PreviewView previewView;
    private Button btnStart;
    private Button btnMobCam;
    private ImageView btnHelp;

    private ProcessCameraProvider cameraProvider;
    private boolean isCameraRunning = false;
    private boolean isMobCamRunning = false;

    private FrameStreamer frameStreamer;
    private ExecutorService analysisExecutor;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        frameStreamer = new FrameStreamer();
        analysisExecutor = Executors.newSingleThreadExecutor();
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mob_cam, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        previewView = view.findViewById(R.id.preview_view);
        btnStart = view.findViewById(R.id.btn_start);
        btnMobCam = view.findViewById(R.id.btn_mob_cam);
        btnHelp = view.findViewById(R.id.btn_help);

        btnStart.setOnClickListener(v -> {
            if (isCameraRunning) {
                stopCamera();
            } else {
                if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST_CODE);
                } else {
                    startCamera();
                }
            }
        });

        btnMobCam.setOnClickListener(v -> {
            if (isMobCamRunning) {
                stopMobCam();
            } else {
                startMobCam();
            }
        });

        btnHelp.setOnClickListener(v -> showUsbDebuggingHelp());
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(requireContext());

        cameraProviderFuture.addListener(() -> {
            try {
                cameraProvider = cameraProviderFuture.get();
                bindPreview(cameraProvider);
                previewView.setVisibility(View.VISIBLE);
                isCameraRunning = true;
                btnStart.setText("Stop");
            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
            }
        }, ContextCompat.getMainExecutor(requireContext()));
    }

    private void bindPreview(ProcessCameraProvider cameraProvider) {
        Preview preview = new Preview.Builder().build();

        CameraSelector cameraSelector = new CameraSelector.Builder()
                .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                .build();

        preview.setSurfaceProvider(previewView.getSurfaceProvider());

        ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();

        imageAnalysis.setAnalyzer(analysisExecutor, imageProxy -> {
            if (isMobCamRunning) {
                frameStreamer.sendFrame(imageProxy);
            } else {
                imageProxy.close();
            }
        });

        cameraProvider.unbindAll();
        cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis);
    }

    private void stopCamera() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        previewView.setVisibility(View.INVISIBLE);
        isCameraRunning = false;
        btnStart.setText("Start");

        if (isMobCamRunning) {
            stopMobCam();
        }
    }

    private void startMobCam() {
        if (!isCameraRunning) {
            startCamera();
        }
        frameStreamer.start();
        isMobCamRunning = true;
        btnMobCam.setText("Stop Mob Cam");
    }

    private void stopMobCam() {
        frameStreamer.stop();
        isMobCamRunning = false;
        btnMobCam.setText("Start Mob Cam");
    }

    private void showUsbDebuggingHelp() {
        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_usb_debugging, null);

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(dialogView)
                .create();

        Button btnClose = dialogView.findViewById(R.id.btn_close);
        btnClose.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_REQUEST_CODE && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        frameStreamer.stop();
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
    }
}