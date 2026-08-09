package com.kgjr.mobcam.fragmets;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Bundle;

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

import com.kgjr.mobcam.R;
import com.kgjr.mobcam.helpers.BackgroundOption;
import com.kgjr.mobcam.helpers.CameraHelper;
import com.kgjr.mobcam.helpers.FrameStreamer;
import com.kgjr.mobcam.helpers.ImageProcessor;
import com.kgjr.mobcam.localDb.SettingSharePreference;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MobCamFragment extends Fragment {

    private static final int CAMERA_REQUEST_CODE = 100;

    private PreviewView previewView;
    private Button btnMobCam;
    private ImageView btnHelp;
    private ImageView btnFlipCam, btnSetting;

    private CameraHelper cameraHelper;
    private boolean isMobCamRunning = false;

    private FrameStreamer frameStreamer;
    private ExecutorService analysisExecutor;
    private SettingSharePreference settingSharePreference;

    private boolean headLockEnabled;
    private boolean removeBackgroundEnabled;
    private int chromaColor;
    private BackgroundOption backgroundOption;
    private String customBackgroundUri;
    private boolean blurEnabled;
    private int blurIntensity;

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
        btnMobCam = view.findViewById(R.id.btn_mob_cam);
        btnHelp = view.findViewById(R.id.btn_help);
        btnFlipCam = view.findViewById(R.id.btn_flip_cam);
        btnSetting = view.findViewById(R.id.btn_setting);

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

        requestCameraPermissionAndStart();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSmartConfigSettings();
    }

    private void loadSmartConfigSettings() {
        headLockEnabled = settingSharePreference.isHeadLockEnabled();
        removeBackgroundEnabled = settingSharePreference.isRemoveBackgroundEnabled();
        chromaColor = settingSharePreference.getChromaColor();
        backgroundOption = settingSharePreference.getBackgroundOption();
        customBackgroundUri = settingSharePreference.getCustomBackgroundUri();
        blurEnabled = settingSharePreference.isBlurEnabled();
        blurIntensity = settingSharePreference.getBlurIntensity();
    }

    private void onFrameAvailable(ImageProxy imageProxy) {
        if (!isMobCamRunning) {
            imageProxy.close();
            return;
        }

        ImageProxy frame = imageProxy;
        frame = ImageProcessor.applyHeadLock(frame, headLockEnabled);
        frame = ImageProcessor.applyBackgroundRemoval(frame, removeBackgroundEnabled, chromaColor);
        frame = ImageProcessor.applyBackgroundReplacement(frame, removeBackgroundEnabled,
                backgroundOption, customBackgroundUri);
        frame = ImageProcessor.applyBlur(frame, blurEnabled, blurIntensity);

        frameStreamer.sendFrame(frame);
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
            // no-op, preview binds itself
        }

        @Override
        public void onCameraError(Exception e) {
            e.printStackTrace();
        }
    };

    private void startMobCam() {
        loadSmartConfigSettings();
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
    }
}