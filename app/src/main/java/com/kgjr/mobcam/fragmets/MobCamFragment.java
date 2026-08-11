package com.kgjr.mobcam.fragmets;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.camera.core.ImageProxy;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import com.kgjr.mobcam.R;
import com.kgjr.mobcam.helpers.BackgroundOption;
import com.kgjr.mobcam.helpers.CameraHelper;
import com.kgjr.mobcam.helpers.FrameStreamer;
import com.kgjr.mobcam.helpers.ImageProcessor;
import com.kgjr.mobcam.localDb.SettingSharePreference;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class MobCamFragment extends Fragment {

    private static final int CAMERA_REQUEST_CODE = 100;
    private static final float DIM_BRIGHTNESS = 0.01f;
    private static final float DEFAULT_BRIGHTNESS = -1f;

    private PreviewView previewView;
    private Button btnMobCam;
    private ImageView btnHelp;
    private ImageView btnFlipCam, btnSetting;
    private TextView btnDim;
    private TextView tvFps;
    private View dimOverlay;

    private CameraHelper cameraHelper;
    private boolean isMobCamRunning = false;

    private FrameStreamer frameStreamer;
    private ExecutorService analysisExecutor;
    private SettingSharePreference settingSharePreference;

    private int contrastProgress;
    private int brightnessProgress;
    private int saturationProgress;
    private int isoValue;
    private int wbPosition;
    private int targetFps;

    private boolean headLockEnabled;
    private boolean removeBackgroundEnabled;
    private int chromaColor;
    private BackgroundOption backgroundOption;
    private String customBackgroundUri;
    private boolean blurEnabled;
    private int blurIntensity;

    private boolean isScreenDimmed = false;
    private GestureDetector doubleTapDetector;

    private final AtomicInteger frameCount = new AtomicInteger(0);
    private final Handler fpsHandler = new Handler(Looper.getMainLooper());
    private Runnable fpsRunnable;

    NavController navController;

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

        settingSharePreference = new SettingSharePreference(requireContext());

        previewView = view.findViewById(R.id.preview_view);
        previewView.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);

        btnMobCam = view.findViewById(R.id.btn_mob_cam);
        btnHelp = view.findViewById(R.id.btn_help);
        btnFlipCam = view.findViewById(R.id.btn_flip_cam);
        btnSetting = view.findViewById(R.id.btn_setting);
        btnDim = view.findViewById(R.id.btn_dim);
        tvFps = view.findViewById(R.id.tv_fps);
        dimOverlay = view.findViewById(R.id.view_dim_overlay);

        navController = Navigation.findNavController(view);

        cameraHelper = new CameraHelper(requireContext(), this, previewView, analysisExecutor,
                this::onFrameAvailable);

        btnMobCam.setOnClickListener(v -> {
            if (isMobCamRunning) {
                stopMobCam();
            } else {
                startMobCam();
            }
        });

        btnHelp.setOnClickListener(v -> showUsbDebuggingHelp());

        btnFlipCam.setOnClickListener(v -> cameraHelper.flip());

        btnSetting.setOnClickListener(v -> navigateToSettings());

        setupDimFeature();
        setupFpsCounter();

        requireActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        requestCameraPermissionAndStart();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSmartConfigSettings();
        applyPreviewColorFilter();
    }

    private void setupDimFeature() {
        btnDim.setOnClickListener(v -> dimScreen());

        doubleTapDetector = new GestureDetector(requireContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(@NonNull MotionEvent e) {
                return true;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (isScreenDimmed) {
                    brightenScreen();
                }
                return true;
            }
        });

        dimOverlay.setOnTouchListener((v, event) -> {
            doubleTapDetector.onTouchEvent(event);
            return true;
        });
    }

    private void dimScreen() {
        dimOverlay.setVisibility(View.VISIBLE);
        dimOverlay.bringToFront();

        WindowManager.LayoutParams params = requireActivity().getWindow().getAttributes();
        params.screenBrightness = DIM_BRIGHTNESS;
        requireActivity().getWindow().setAttributes(params);

        isScreenDimmed = true;
        btnDim.setText("Dimmed");
    }

    private void brightenScreen() {
        dimOverlay.setVisibility(View.GONE);

        WindowManager.LayoutParams params = requireActivity().getWindow().getAttributes();
        params.screenBrightness = DEFAULT_BRIGHTNESS;
        requireActivity().getWindow().setAttributes(params);

        isScreenDimmed = false;
        btnDim.setText("Dim");
    }

    private void setupFpsCounter() {
        fpsRunnable = new Runnable() {
            @Override
            public void run() {
                int fps = frameCount.getAndSet(0);
                if (tvFps != null) {
                    tvFps.setText(fps + " FPS");
                }
                fpsHandler.postDelayed(this, 1000);
            }
        };
        fpsHandler.post(fpsRunnable);
    }

    private void loadSmartConfigSettings() {
        contrastProgress = settingSharePreference.getContrast();
        brightnessProgress = settingSharePreference.getBrightness();
        saturationProgress = settingSharePreference.getSaturation();
        isoValue = settingSharePreference.getIso();
        wbPosition = settingSharePreference.getWbPosition();
        targetFps = settingSharePreference.getTargetFps();

        headLockEnabled = settingSharePreference.isHeadLockEnabled();
        removeBackgroundEnabled = settingSharePreference.isRemoveBackgroundEnabled();
        chromaColor = settingSharePreference.getChromaColor();
        backgroundOption = settingSharePreference.getBackgroundOption();
        customBackgroundUri = settingSharePreference.getCustomBackgroundUri();
        blurEnabled = settingSharePreference.isBlurEnabled();
        blurIntensity = settingSharePreference.getBlurIntensity();

        if (cameraHelper != null) {
            cameraHelper.setTargetFps(targetFps);
        }
    }

    private void applyPreviewColorFilter() {
        if (previewView == null) {
            return;
        }
        Paint paint = ImageProcessor.buildFilterPaint(contrastProgress, brightnessProgress,
                saturationProgress, isoValue, wbPosition);
        previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    private void onFrameAvailable(ImageProxy imageProxy) {
        if (!isMobCamRunning) {
            imageProxy.close();
            return;
        }

        if (!ImageProcessor.shouldProcessFrame(targetFps)) {
            imageProxy.close();
            return;
        }

        ImageProcessor.applyManualControls(imageProxy, contrastProgress, brightnessProgress,
                saturationProgress, isoValue, wbPosition);

        Bitmap frame = ImageProcessor.applyHeadLock(imageProxy, headLockEnabled);
        imageProxy.close();
        frame = ImageProcessor.applyBackgroundRemoval(frame, removeBackgroundEnabled, chromaColor);
        frame = ImageProcessor.applyBackgroundReplacement(frame, removeBackgroundEnabled,
                backgroundOption, customBackgroundUri);
        frame = ImageProcessor.applyBlur(frame, blurEnabled, blurIntensity);

        frameCount.incrementAndGet();
        frameStreamer.sendFrame(ImageProcessor.bitmapToJpeg(frame));
    }

    private void navigateToSettings() {
        navController.navigate(R.id.action_mobCamFragment_to_settingFragment);
    }

    private void requestCameraPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST_CODE);
        } else {
            cameraHelper.start(cameraStartListener);
        }
    }

    private final CameraHelper.CameraStartListener cameraStartListener = new CameraHelper.CameraStartListener() {
        @Override
        public void onCameraStarted() {
            applyPreviewColorFilter();
        }

        @Override
        public void onCameraError(Exception e) {
            e.printStackTrace();
        }
    };

    private void startMobCam() {
        loadSmartConfigSettings();
        applyPreviewColorFilter();
        if (!cameraHelper.isRunning()) {
            cameraHelper.start(cameraStartListener);
        }
        frameStreamer.start();
        isMobCamRunning = true;
        btnMobCam.setText("Stop Mob Cam");
    }

    private void stopMobCam() {
        frameStreamer.stop();
        isMobCamRunning = false;
        btnMobCam.setText("Start Mob Cam");
        frameCount.set(0);
        if (tvFps != null) {
            tvFps.setText("0 FPS");
        }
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
            cameraHelper.start(cameraStartListener);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        frameStreamer.stop();
        if (cameraHelper != null) {
            cameraHelper.stop();
        }
        fpsHandler.removeCallbacks(fpsRunnable);
        requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (isScreenDimmed) {
            brightenScreen();
        }
    }
}