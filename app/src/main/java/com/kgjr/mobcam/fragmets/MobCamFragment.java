package com.kgjr.mobcam.fragmets;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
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
import android.widget.Toast;

import com.kgjr.mobcam.R;
import com.kgjr.mobcam.helpers.AudioFormatOption;
import com.kgjr.mobcam.helpers.AudioStreamer;
import com.kgjr.mobcam.helpers.BackgroundOption;
import com.kgjr.mobcam.helpers.CameraHelper;
import com.kgjr.mobcam.helpers.ConfigPayload;
import com.kgjr.mobcam.helpers.FrameRateLimiter;
import com.kgjr.mobcam.helpers.FrameStreamer;
import com.kgjr.mobcam.helpers.ImageProcessor;
import com.kgjr.mobcam.helpers.RawFrameEncoder;
import com.kgjr.mobcam.localDb.SettingSharePreference;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class MobCamFragment extends Fragment {

    private static final int CAMERA_REQUEST_CODE = 100;
    private static final int AUDIO_REQUEST_CODE = 101;
    private static final float DIM_BRIGHTNESS = 0.01f;
    private static final float DEFAULT_BRIGHTNESS = -1f;

    private PreviewView previewView;
    private Button btnMobCam;
    private ImageView btnHelp;
    private ImageView btnFlipCam, btnSetting;
    private ImageView btnMic;
    private TextView btnDim;
    private TextView btnUsePc;
    private TextView tvPcStatus;
    private TextView tvMicStatus;
    private TextView tvFps;
    private View dimOverlay;

    private CameraHelper cameraHelper;
    private boolean isMobCamRunning = false;

    private FrameStreamer frameStreamer;
    private AudioStreamer audioStreamer;
    private ExecutorService analysisExecutor;
    private ExecutorService configExecutor;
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

    private boolean usePcEnabled;
    private boolean micEnabled;
    private AudioFormatOption audioFormat;
    private int lastFrameWidth;
    private int lastFrameHeight;
    private boolean frameSizeReported;

    private boolean isScreenDimmed = false;
    private GestureDetector doubleTapDetector;

    private final FrameRateLimiter frameRateLimiter = new FrameRateLimiter();
    private final AtomicInteger frameCount = new AtomicInteger(0);
    private final AtomicLong encodeNanos = new AtomicLong(0);
    private final Handler fpsHandler = new Handler(Looper.getMainLooper());
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable fpsRunnable;

    NavController navController;

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mob_cam, container, false);
    }

    /**
     * Everything backed by a thread or a socket is created here, not in onCreate.
     * Navigating to Settings destroys this view but keeps the fragment instance,
     * so onViewCreated runs again on the same object; anything created once in
     * onCreate would still be the released copy from the previous view.
     */
    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        analysisExecutor = Executors.newSingleThreadExecutor();
        configExecutor = Executors.newSingleThreadExecutor();
        frameStreamer = new FrameStreamer();
        frameStreamer.setListener(streamerListener);

        audioStreamer = new AudioStreamer();
        audioStreamer.setListener(audioListener);

        settingSharePreference = new SettingSharePreference(requireContext());
        usePcEnabled = settingSharePreference.isUsePcEnabled();
        micEnabled = settingSharePreference.isMicEnabled();
        audioFormat = settingSharePreference.getAudioFormat();
        audioStreamer.setFormat(audioFormat);

        previewView = view.findViewById(R.id.preview_view);
        previewView.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);

        btnMobCam = view.findViewById(R.id.btn_mob_cam);
        btnHelp = view.findViewById(R.id.btn_help);
        btnFlipCam = view.findViewById(R.id.btn_flip_cam);
        btnSetting = view.findViewById(R.id.btn_setting);
        btnMic = view.findViewById(R.id.btn_mic);
        btnDim = view.findViewById(R.id.btn_dim);
        btnUsePc = view.findViewById(R.id.btn_use_pc);
        tvPcStatus = view.findViewById(R.id.tv_pc_status);
        tvMicStatus = view.findViewById(R.id.tv_mic_status);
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
        btnFlipCam.setOnClickListener(v -> {
            cameraHelper.flip();
            frameRateLimiter.reset();
        });
        btnSetting.setOnClickListener(v -> navigateToSettings());
        btnUsePc.setOnClickListener(v -> toggleUsePc());

        btnMic.setOnClickListener(v -> toggleMic());
        btnMic.setOnLongClickListener(v -> {
            showAudioFormatDialog();
            return true;
        });

        setupDimFeature();
        setupFpsCounter();
        refreshUsePcUi();
        refreshMicUi();

        if (getActivity() != null) {
            getActivity().getWindow()
                    .addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        requestCameraPermissionAndStart();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSmartConfigSettings();
        applyPreviewColorFilter();
        // Settings may have changed while away, so drop any stream and let the
        // next start perform a fresh handshake with the new values.
        stopMobCam();
    }

    /** Flips between phone-side and PC-side processing and remembers the choice. */
    private void toggleUsePc() {
        usePcEnabled = !usePcEnabled;
        settingSharePreference.saveUsePc(usePcEnabled);
        refreshUsePcUi();
        applyPreviewColorFilter();
        frameRateLimiter.reset();

        if (usePcEnabled) {
            releasePhoneAiModels();
        }
        if (isMobCamRunning) {
            frameSizeReported = false;
            pushConfigToDesktop();
        }
    }

    private void refreshUsePcUi() {
        if (btnUsePc == null) {
            return;
        }
        btnUsePc.setText(usePcEnabled ? "Using PC" : "Use PC");
        btnUsePc.setBackgroundColor(usePcEnabled ? 0xCC00B140 : 0x66000000);
        if (!isMobCamRunning && tvPcStatus != null) {
            tvPcStatus.setText(usePcEnabled ? "PC will process frames" : "Phone processes frames");
        }
    }

    // ------------------------------------------------------------------ mic

    /**
     * The mic button records intent only. Audio actually starts with Start Mob
     * Cam, and toggling mid-stream starts or stops the audio socket without
     * touching the video one.
     */
    private void toggleMic() {
        if (!micEnabled && !hasAudioPermission()) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    AUDIO_REQUEST_CODE);
            return;
        }

        micEnabled = !micEnabled;
        settingSharePreference.saveMicEnabled(micEnabled);
        refreshMicUi();

        if (!isMobCamRunning || audioStreamer == null) {
            return;
        }
        if (micEnabled) {
            startAudioStream();
        } else {
            audioStreamer.stop();
        }
    }

    private void refreshMicUi() {
        if (btnMic == null) {
            return;
        }
        btnMic.setImageResource(micEnabled ? R.drawable.mic_on : R.drawable.mic_off);
        btnMic.setBackgroundColor(micEnabled ? 0xCC00B140 : 0x66000000);
        if (tvMicStatus != null && !isMobCamRunning) {
            tvMicStatus.setText(micEnabled ? audioFormat.label : "");
        }
    }

    /**
     * Lets the user pick the capture format. Offered as a long-press on the mic
     * button rather than a Settings row, so the whole audio control lives in one
     * place. Changing it mid-stream restarts only the audio socket, because the
     * desktop opens its output device to match the announced format.
     */
    private void showAudioFormatDialog() {
        AudioFormatOption[] options = AudioFormatOption.values();
        int current = audioFormat.ordinal();

        new AlertDialog.Builder(requireContext())
                .setTitle("Microphone format")
                .setSingleChoiceItems(AudioFormatOption.labels(), current, (dialog, which) -> {
                    dialog.dismiss();
                    applyAudioFormat(options[which]);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyAudioFormat(AudioFormatOption option) {
        if (option == audioFormat) {
            return;
        }
        audioFormat = option;
        settingSharePreference.saveAudioFormat(option);

        boolean restart = isMobCamRunning && micEnabled && audioStreamer != null;
        if (restart) {
            audioStreamer.stop();
        }
        if (audioStreamer != null) {
            audioStreamer.setFormat(option);
        }
        if (restart) {
            startAudioStream();
        }
        refreshMicUi();
        postMicStatus(option.label);
    }

    private void startAudioStream() {
        if (audioStreamer == null || audioStreamer.isReleased()) {
            return;
        }
        if (!hasAudioPermission()) {
            postMicStatus("Mic permission denied");
            return;
        }
        audioStreamer.setFormat(audioFormat);
        audioStreamer.start();
    }

    private boolean hasAudioPermission() {
        return ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private final AudioStreamer.Listener audioListener = new AudioStreamer.Listener() {
        @Override
        public void onStatus(String message) {
            postMicStatus(message);
        }

        @Override
        public void onError(String message) {
            postMicStatus(message);
            uiHandler.post(() -> {
                if (isAdded()) {
                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                }
            });
        }
    };

    private void postMicStatus(String message) {
        uiHandler.post(() -> {
            if (tvMicStatus != null && isAdded()) {
                tvMicStatus.setText(message);
            }
        });
    }

    /**
     * Frees the on-device segmentation model, which PC mode never needs.
     * Head-lock is only reset, not released: its detector is a static field that
     * cannot be recreated once closed, so releasing it would break head-lock for
     * the rest of the process.
     */
    private void releasePhoneAiModels() {
        ImageProcessor.releaseSegmenter();
        ImageProcessor.resetHeadLock();
    }

    private final FrameStreamer.Listener streamerListener = new FrameStreamer.Listener() {
        @Override
        public void onClientConnected(String address) {
            postStatus("Desktop connected, handshaking...");
        }

        @Override
        public void onReady(String mode, int outputWidth, int outputHeight, String aiStatus) {
            String size = outputWidth > 0 ? outputWidth + "x" + outputHeight : "";
            String detail = aiStatus == null || aiStatus.isEmpty() ? "" : " - " + aiStatus;
            postStatus("Streaming (" + mode + ") " + size + detail);
        }

        @Override
        public void onHandshakeTimeout() {
            postStatus("No desktop ACK, streaming anyway");
        }

        @Override
        public void onClientDisconnected() {
            postStatus("Desktop disconnected");
        }
    };

    /** Updates the status line only while the view is still alive. */
    private void postStatus(String message) {
        uiHandler.post(() -> {
            if (tvPcStatus != null && isAdded()) {
                tvPcStatus.setText(message);
            }
        });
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
        if (getActivity() == null) {
            return;
        }
        dimOverlay.setVisibility(View.VISIBLE);
        dimOverlay.bringToFront();

        WindowManager.LayoutParams params = getActivity().getWindow().getAttributes();
        params.screenBrightness = DIM_BRIGHTNESS;
        getActivity().getWindow().setAttributes(params);

        isScreenDimmed = true;
        btnDim.setText("Dimmed");
    }

    private void brightenScreen() {
        if (getActivity() == null) {
            return;
        }
        dimOverlay.setVisibility(View.GONE);

        WindowManager.LayoutParams params = getActivity().getWindow().getAttributes();
        params.screenBrightness = DEFAULT_BRIGHTNESS;
        getActivity().getWindow().setAttributes(params);

        isScreenDimmed = false;
        btnDim.setText("Dim");
    }

    private void setupFpsCounter() {
        fpsRunnable = new Runnable() {
            @Override
            public void run() {
                int fps = frameCount.getAndSet(0);
                long nanos = encodeNanos.getAndSet(0);
                if (tvFps != null) {
                    String detail = fps > 0 && nanos > 0
                            ? "  " + (nanos / fps / 1_000_000L) + " ms/frame" : "";
                    tvFps.setText(fps + " FPS" + detail);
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

        usePcEnabled = settingSharePreference.isUsePcEnabled();
        micEnabled = settingSharePreference.isMicEnabled();
        audioFormat = settingSharePreference.getAudioFormat();

        if (cameraHelper != null) {
            cameraHelper.setTargetFps(targetFps);
        }
    }

    /**
     * Applies the colour controls to the local preview.
     *
     * Skipped in PC mode: the desktop applies the colour pass there, and a
     * hardware layer with a colour matrix costs a full-screen GPU pass on every
     * frame for no benefit.
     */
    private void applyPreviewColorFilter() {
        if (previewView == null) {
            return;
        }
        if (usePcEnabled) {
            previewView.setLayerType(View.LAYER_TYPE_NONE, null);
            return;
        }
        Paint paint = ImageProcessor.buildFilterPaint(contrastProgress, brightnessProgress,
                saturationProgress, isoValue, wbPosition);
        previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    /**
     * Per-frame entry point. In PC mode the frame is only made upright and
     * compressed; every effect is applied by the desktop instead.
     */
    private void onFrameAvailable(ImageProxy imageProxy) {
        FrameStreamer streamer = frameStreamer;
        if (!isMobCamRunning || streamer == null) {
            imageProxy.close();
            return;
        }

        if (!frameRateLimiter.allow(targetFps)) {
            imageProxy.close();
            return;
        }

        if (usePcEnabled) {
            streamRawFrame(imageProxy, streamer);
            return;
        }

        ImageProcessor.applyManualControls(imageProxy, contrastProgress, brightnessProgress,
                saturationProgress, isoValue, wbPosition);

        Bitmap frame = ImageProcessor.applyHeadLock(imageProxy, headLockEnabled);
        imageProxy.close();
        if (frame == null) {
            return;
        }

        Context context = getContext();
        if (context == null) {
            return;
        }
        frame = ImageProcessor.applyBackgroundReplacement(context, frame, removeBackgroundEnabled,
                backgroundOption, customBackgroundUri, chromaColor);
        frame = ImageProcessor.applyBlur(frame, blurEnabled, blurIntensity);

        frameCount.incrementAndGet();
        streamer.sendFrame(ImageProcessor.bitmapToJpeg(frame));
    }

    private void streamRawFrame(ImageProxy imageProxy, FrameStreamer streamer) {
        lastFrameWidth = imageProxy.getWidth();
        lastFrameHeight = imageProxy.getHeight();

        long started = System.nanoTime();
        byte[] jpeg = RawFrameEncoder.encode(imageProxy, RawFrameEncoder.DEFAULT_QUALITY,
                RawFrameEncoder.NO_LIMIT);
        encodeNanos.addAndGet(System.nanoTime() - started);
        imageProxy.close();
        if (jpeg == null) {
            return;
        }

        frameCount.incrementAndGet();
        streamer.sendFrame(jpeg);
        reportFrameSizeOnce(streamer);
    }

    /** Tells the desktop the real capture size once it is known. */
    private void reportFrameSizeOnce(FrameStreamer streamer) {
        if (frameSizeReported || !streamer.isReady()) {
            return;
        }
        frameSizeReported = true;
        streamer.sendSettings(ConfigPayload.frameSizeJson(lastFrameWidth, lastFrameHeight));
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
        if (frameStreamer == null || cameraHelper == null) {
            return;
        }
        loadSmartConfigSettings();
        applyPreviewColorFilter();
        refreshMicUi();
        if (!cameraHelper.isRunning()) {
            cameraHelper.start(cameraStartListener);
        }
        if (usePcEnabled) {
            releasePhoneAiModels();
        }

        frameRateLimiter.reset();
        encodeNanos.set(0);
        frameSizeReported = false;
        isMobCamRunning = true;
        btnMobCam.setText("Stop Mob Cam");
        tvPcStatus.setText("Waiting for the desktop app...");

        buildConfigAsync(payload -> {
            FrameStreamer streamer = frameStreamer;
            if (streamer != null) {
                streamer.setConfig(payload);
                streamer.start(payload);
            }
        });

        if (micEnabled) {
            startAudioStream();
        }
    }

    private void pushConfigToDesktop() {
        buildConfigAsync(payload -> {
            FrameStreamer streamer = frameStreamer;
            if (streamer != null) {
                streamer.updateConfig(payload);
            }
        });
    }

    /**
     * Builds the handshake payload off the main thread; it decodes a bitmap.
     * The context and preferences are captured before handing over, because the
     * fragment may already be detached by the time the worker runs.
     */
    private void buildConfigAsync(ConfigConsumer consumer) {
        ExecutorService executor = configExecutor;
        Context context = getContext();
        if (executor == null || executor.isShutdown() || context == null) {
            return;
        }

        final Context appContext = context.getApplicationContext();
        final SettingSharePreference prefs = settingSharePreference;
        final boolean usePc = usePcEnabled;
        final int width = lastFrameWidth;
        final int height = lastFrameHeight;

        try {
            executor.execute(() -> consumer.accept(
                    ConfigPayload.build(appContext, prefs, usePc, width, height)));
        } catch (RejectedExecutionException ignored) {
        }
    }

    private interface ConfigConsumer {
        void accept(ConfigPayload payload);
    }

    /** Stops streaming and resets the controls. Safe to call when already stopped. */
    private void stopMobCam() {
        if (frameStreamer != null) {
            frameStreamer.stop();
        }
        if (audioStreamer != null) {
            audioStreamer.stop();
        }
        isMobCamRunning = false;
        frameCount.set(0);
        encodeNanos.set(0);
        frameRateLimiter.reset();
        if (btnMobCam != null) {
            btnMobCam.setText("Start Mob Cam");
        }
        if (tvFps != null) {
            tvFps.setText("0 FPS");
        }
        refreshUsePcUi();
        refreshMicUi();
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
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;

        if (requestCode == CAMERA_REQUEST_CODE && granted && cameraHelper != null) {
            cameraHelper.start(cameraStartListener);
            return;
        }

        if (requestCode == AUDIO_REQUEST_CODE) {
            if (granted) {
                // Re-enter the toggle now that the permission check will pass.
                toggleMic();
            } else {
                postMicStatus("Mic permission denied");
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        isMobCamRunning = false;

        if (frameStreamer != null) {
            frameStreamer.setListener(null);
            frameStreamer.release();
            frameStreamer = null;
        }
        if (audioStreamer != null) {
            audioStreamer.setListener(null);
            audioStreamer.release();
            audioStreamer = null;
        }
        if (cameraHelper != null) {
            cameraHelper.stop();
            cameraHelper = null;
        }
        if (analysisExecutor != null) {
            analysisExecutor.shutdown();
            analysisExecutor = null;
        }
        if (configExecutor != null) {
            configExecutor.shutdown();
            configExecutor = null;
        }

        fpsHandler.removeCallbacks(fpsRunnable);
        uiHandler.removeCallbacksAndMessages(null);

        if (getActivity() != null) {
            getActivity().getWindow()
                    .clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (isScreenDimmed) {
                brightenScreen();
            }
        }
        isScreenDimmed = false;

        previewView = null;
        btnMobCam = null;
        btnUsePc = null;
        btnMic = null;
        tvPcStatus = null;
        tvMicStatus = null;
        tvFps = null;
    }
}