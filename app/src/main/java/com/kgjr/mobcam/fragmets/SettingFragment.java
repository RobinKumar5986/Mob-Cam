package com.kgjr.mobcam.fragmets;

import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.ImageProxy;
import androidx.camera.view.PreviewView;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.kgjr.mobcam.R;
import com.kgjr.mobcam.adapters.BackgroundAdapter;
import com.kgjr.mobcam.helpers.BackgroundItem;
import com.kgjr.mobcam.helpers.BackgroundOption;
import com.kgjr.mobcam.helpers.CameraHelper;
import com.kgjr.mobcam.helpers.HueSliderDrawable;
import com.kgjr.mobcam.helpers.ImageProcessor;
import com.kgjr.mobcam.helpers.WhiteBalancePreset;
import com.kgjr.mobcam.localDb.SettingSharePreference;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SettingFragment extends Fragment {

    private PreviewView previewView;
    private ImageView btnBack;
    private ImageView btnFlipCamera;

    private SeekBar seekContrast;
    private SeekBar seekBrightness;
    private SeekBar seekSaturation;
    private SeekBar seekIso;
    private SeekBar seekWbManual;
    private SeekBar seekFps;
    private TextView tvContrastValue;
    private TextView tvBrightnessValue;
    private TextView tvSaturationValue;
    private TextView tvIsoValue;
    private TextView tvFpsValue;
    private ChipGroup chipGroupWb;
    private Chip chipTungsten;
    private Chip chipIncandescent;
    private Chip chipSunny;
    private Chip chipCloudy;
    private Chip chipSunset;

    private Chip chipHeadLock;
    private Chip chipRemoveBackground;
    private Chip chipBlur;
    private View panelRemoveBackground;
    private View chromaColorPreview;
    private SeekBar seekChromaColor;
    private RecyclerView recyclerBackground;
    private BackgroundAdapter backgroundAdapter;
    private View panelBlur;
    private SeekBar seekBlurIntensity;
    private TextView tvBlurValue;

    private FloatingActionButton btnSave;
    private FloatingActionButton btnCancel;
    private FloatingActionButton btnReset;

    private CameraHelper cameraHelper;
    private ExecutorService analysisExecutor;
    private SettingSharePreference settingSharePreference;
    private ActivityResultLauncher<String> pickImageLauncher;

    private int savedContrast;
    private int savedBrightness;
    private int savedSaturation;
    private int savedIso;
    private String savedWbMode;
    private int savedWbPosition;
    private boolean savedHeadLock;
    private boolean savedRemoveBackground;
    private int savedChromaColor;
    private BackgroundOption savedBackgroundOption;
    private String savedCustomBackgroundUri;
    private boolean savedBlurEnabled;
    private int savedBlurIntensity;
    private int savedFps;

    private int contrastProgress;
    private int brightnessProgress;
    private int saturationProgress;
    private int isoValue;
    private String wbMode;
    private int wbPosition;
    private boolean suppressWbEvents;
    private boolean useFrontCamera;

    private boolean headLockEnabled;
    private boolean removeBackgroundEnabled;
    private int chromaColor;
    private BackgroundOption backgroundOption;
    private String customBackgroundUri;
    private boolean blurEnabled;
    private int blurIntensity;
    private int fpsValue;
    private int maxSupportedFps;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        analysisExecutor = Executors.newSingleThreadExecutor();

        pickImageLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null) {
                return;
            }
            try {
                requireContext().getContentResolver().takePersistableUriPermission(uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
            }
            customBackgroundUri = uri.toString();
            backgroundOption = BackgroundOption.CUSTOM;
            if (backgroundAdapter != null) {
                backgroundAdapter.setSelected(backgroundOption);
            }
            refreshBackgroundItems();
        });
    }

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_setting, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        loadSavedState();
        bindViews(view);
        setupCamera();
        setupBackAndFlip(view);
        setupColorSliders();
        setupIsoSlider();
        setupFpsSlider();
        setupWhiteBalance();
        setupSmartConfig();
        setupActionButtons(view);

        syncWbUiToState();
        applyColorFilter();
    }

    private void loadSavedState() {
        settingSharePreference = new SettingSharePreference(requireContext());

        savedContrast = settingSharePreference.getContrast();
        savedBrightness = settingSharePreference.getBrightness();
        savedSaturation = settingSharePreference.getSaturation();
        savedIso = settingSharePreference.getIso();
        savedWbMode = settingSharePreference.getWbMode();
        savedWbPosition = settingSharePreference.getWbPosition();
        savedHeadLock = settingSharePreference.isHeadLockEnabled();
        savedRemoveBackground = settingSharePreference.isRemoveBackgroundEnabled();
        savedChromaColor = settingSharePreference.getChromaColor();
        savedBackgroundOption = settingSharePreference.getBackgroundOption();
        savedCustomBackgroundUri = settingSharePreference.getCustomBackgroundUri();
        savedBlurEnabled = settingSharePreference.isBlurEnabled();
        savedBlurIntensity = settingSharePreference.getBlurIntensity();
        savedFps = settingSharePreference.getTargetFps();

        contrastProgress = savedContrast;
        brightnessProgress = savedBrightness;
        saturationProgress = savedSaturation;
        isoValue = savedIso;
        wbMode = savedWbMode;
        wbPosition = savedWbPosition;
        headLockEnabled = savedHeadLock;
        removeBackgroundEnabled = savedRemoveBackground;
        chromaColor = savedChromaColor;
        backgroundOption = savedBackgroundOption;
        customBackgroundUri = savedCustomBackgroundUri;
        blurEnabled = savedBlurEnabled;
        blurIntensity = savedBlurIntensity;
        fpsValue = savedFps;
        useFrontCamera = settingSharePreference.isFrontCamera();
    }

    private void bindViews(View view) {
        previewView = view.findViewById(R.id.preview_view_setting);
        btnBack = view.findViewById(R.id.btn_back_setting);
        btnFlipCamera = view.findViewById(R.id.btn_flip_camera_setting);

        seekContrast = view.findViewById(R.id.seek_contrast);
        seekBrightness = view.findViewById(R.id.seek_brightness);
        seekSaturation = view.findViewById(R.id.seek_saturation);
        seekIso = view.findViewById(R.id.seek_iso);
        seekWbManual = view.findViewById(R.id.seek_wb_manual);
        seekFps = view.findViewById(R.id.seek_fps);
        tvContrastValue = view.findViewById(R.id.tv_contrast_value);
        tvBrightnessValue = view.findViewById(R.id.tv_brightness_value);
        tvSaturationValue = view.findViewById(R.id.tv_saturation_value);
        tvIsoValue = view.findViewById(R.id.tv_iso_value);
        tvFpsValue = view.findViewById(R.id.tv_fps_value);
        chipGroupWb = view.findViewById(R.id.chip_group_wb);
        chipTungsten = view.findViewById(R.id.chip_tungsten);
        chipIncandescent = view.findViewById(R.id.chip_incandescent);
        chipSunny = view.findViewById(R.id.chip_sunny);
        chipCloudy = view.findViewById(R.id.chip_cloudy);
        chipSunset = view.findViewById(R.id.chip_sunset);

        chipHeadLock = view.findViewById(R.id.chip_head_lock);
        chipRemoveBackground = view.findViewById(R.id.chip_remove_background);
        chipBlur = view.findViewById(R.id.chip_blur);
        panelRemoveBackground = view.findViewById(R.id.panel_remove_background);
        chromaColorPreview = view.findViewById(R.id.view_chroma_preview);
        seekChromaColor = view.findViewById(R.id.seek_chroma_color);
        recyclerBackground = view.findViewById(R.id.recycler_background);
        panelBlur = view.findViewById(R.id.panel_blur);
        seekBlurIntensity = view.findViewById(R.id.seek_blur_intensity);
        tvBlurValue = view.findViewById(R.id.tv_blur_value);

        btnSave = view.findViewById(R.id.btn_save_setting);
        btnCancel = view.findViewById(R.id.btn_cancel_setting);
        btnReset = view.findViewById(R.id.btn_reset_setting);
    }

    private void setupCamera() {
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        previewView.setScaleType(PreviewView.ScaleType.FIT_CENTER);

        cameraHelper = new CameraHelper(requireContext(), this, previewView, analysisExecutor,
                this::processFrame);

        cameraHelper.start(new CameraHelper.CameraStartListener() {
            @Override
            public void onCameraStarted() {
                applyColorFilter();
            }

            @Override
            public void onCameraError(Exception e) {
                e.printStackTrace();
            }
        });
    }

    /**
     * Releases each analysed frame without processing it.
     *
     * The colour controls are previewed through the hardware layer filter on the
     * PreviewView, and the effect stages produce a Bitmap this screen never
     * displays, so running them here would load the segmentation model and burn
     * CPU for a result that is thrown away.
     */
    private void processFrame(ImageProxy imageProxy) {
        imageProxy.close();
    }

    private void setupBackAndFlip(View view) {
        btnBack.setOnClickListener(v -> Navigation.findNavController(view).navigateUp());

        btnFlipCamera.setOnClickListener(v -> {
            cameraHelper.flip();
            useFrontCamera = cameraHelper.isFrontFacing();
            settingSharePreference.saveCameraFacing(useFrontCamera);
            refreshFpsRangeForCurrentLens();
        });
    }

    private void setupColorSliders() {
        seekContrast.setProgress(contrastProgress);
        seekBrightness.setProgress(brightnessProgress);
        seekSaturation.setProgress(saturationProgress);
        tvContrastValue.setText(String.valueOf(contrastProgress));
        tvBrightnessValue.setText(String.valueOf(brightnessProgress));
        tvSaturationValue.setText(String.valueOf(saturationProgress));

        seekContrast.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                contrastProgress = progress;
                tvContrastValue.setText(String.valueOf(progress));
                applyColorFilter();
            }
        });

        seekBrightness.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                brightnessProgress = progress;
                tvBrightnessValue.setText(String.valueOf(progress));
                applyColorFilter();
            }
        });

        seekSaturation.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                saturationProgress = progress;
                tvSaturationValue.setText(String.valueOf(progress));
                applyColorFilter();
            }
        });
    }

    private void setupIsoSlider() {
        seekIso.setMax(SettingSharePreference.MAX_ISO - SettingSharePreference.MIN_ISO);
        seekIso.setProgress(isoValue - SettingSharePreference.MIN_ISO);
        tvIsoValue.setText(getString(R.string.iso_value_format, isoValue));

        seekIso.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                isoValue = progress + SettingSharePreference.MIN_ISO;
                tvIsoValue.setText(getString(R.string.iso_value_format, isoValue));
                applyColorFilter();
            }
        });
    }

    private void setupFpsSlider() {
        maxSupportedFps = cameraHelper.getMaxSupportedFps(useFrontCamera);
        fpsValue = clampFps(fpsValue);

        seekFps.setMax(maxSupportedFps - CameraHelper.MIN_FPS);
        seekFps.setProgress(fpsValue - CameraHelper.MIN_FPS);
        tvFpsValue.setText(getString(R.string.fps_value_format, fpsValue));

        seekFps.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                fpsValue = progress + CameraHelper.MIN_FPS;
                tvFpsValue.setText(getString(R.string.fps_value_format, fpsValue));
                if (fromUser) {
                    applyTargetFps();
                }
            }
        });
    }

    private void refreshFpsRangeForCurrentLens() {
        maxSupportedFps = cameraHelper.getMaxSupportedFps(useFrontCamera);
        fpsValue = clampFps(fpsValue);

        seekFps.setMax(maxSupportedFps - CameraHelper.MIN_FPS);
        seekFps.setProgress(fpsValue - CameraHelper.MIN_FPS);
        tvFpsValue.setText(getString(R.string.fps_value_format, fpsValue));
        applyTargetFps();
    }

    private int clampFps(int fps) {
        return Math.max(CameraHelper.MIN_FPS, Math.min(fps, maxSupportedFps));
    }

    private void applyTargetFps() {
        if (cameraHelper != null) {
            cameraHelper.setTargetFps(fpsValue);
        }
    }

    private void setupWhiteBalance() {
        seekWbManual.setMax(100);

        seekWbManual.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                wbPosition = progress;
                wbMode = SettingSharePreference.WB_MODE_MANUAL;
                suppressWbEvents = true;
                chipGroupWb.clearCheck();
                suppressWbEvents = false;
                applyColorFilter();
            }
        });

        bindWbChip(chipTungsten, WhiteBalancePreset.TUNGSTEN);
        bindWbChip(chipIncandescent, WhiteBalancePreset.INCANDESCENT);
        bindWbChip(chipSunny, WhiteBalancePreset.SUNNY);
        bindWbChip(chipCloudy, WhiteBalancePreset.CLOUDY);
        bindWbChip(chipSunset, WhiteBalancePreset.SUNSET);
    }

    private void bindWbChip(Chip chip, WhiteBalancePreset preset) {
        chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressWbEvents || !isChecked) {
                return;
            }
            wbMode = preset.name();
            wbPosition = preset.sliderPosition;
            seekWbManual.setProgress(wbPosition);
            applyColorFilter();
        });
    }

    private void syncWbUiToState() {
        suppressWbEvents = true;
        seekWbManual.setProgress(wbPosition);
        if (SettingSharePreference.WB_MODE_MANUAL.equals(wbMode)) {
            chipGroupWb.clearCheck();
        } else {
            chipForPreset(presetOrManual(wbMode)).setChecked(true);
        }
        suppressWbEvents = false;
    }

    /** Parses a stored white balance mode, tolerating a value we no longer ship. */
    private WhiteBalancePreset presetOrManual(String mode) {
        try {
            return WhiteBalancePreset.valueOf(mode);
        } catch (IllegalArgumentException | NullPointerException e) {
            wbMode = SettingSharePreference.WB_MODE_MANUAL;
            return WhiteBalancePreset.SUNNY;
        }
    }

    private Chip chipForPreset(WhiteBalancePreset preset) {
        switch (preset) {
            case TUNGSTEN:
                return chipTungsten;
            case INCANDESCENT:
                return chipIncandescent;
            case SUNNY:
                return chipSunny;
            case CLOUDY:
                return chipCloudy;
            case SUNSET:
            default:
                return chipSunset;
        }
    }

    private void setupSmartConfig() {
        seekChromaColor.setMax(360);
        seekChromaColor.setProgressDrawable(new HueSliderDrawable(dpToPx(14)));

        seekChromaColor.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                chromaColor = HueSliderDrawable.colorForHue(progress);
                chromaColorPreview.setBackgroundColor(chromaColor);
            }
        });

        chipHeadLock.setOnCheckedChangeListener((btn, checked) -> headLockEnabled = checked);

        chipRemoveBackground.setOnCheckedChangeListener((btn, checked) -> {
            removeBackgroundEnabled = checked;
            panelRemoveBackground.setVisibility(checked ? View.VISIBLE : View.GONE);
        });

        chipBlur.setOnCheckedChangeListener((btn, checked) -> {
            blurEnabled = checked;
            panelBlur.setVisibility(checked ? View.VISIBLE : View.GONE);
        });

        setupBackgroundRecycler();

        seekBlurIntensity.setMax(100);

        seekBlurIntensity.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                blurIntensity = progress;
                tvBlurValue.setText(String.valueOf(progress));
            }
        });

        refreshSmartConfigUi();
    }

    private void setupBackgroundRecycler() {
        backgroundAdapter = new BackgroundAdapter(item -> {
            if (item.type == BackgroundItem.ItemType.ADD) {
                pickImageLauncher.launch("image/*");
            } else {
                selectBackground(item.option);
            }
        });

        recyclerBackground.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        recyclerBackground.setAdapter(backgroundAdapter);

        refreshBackgroundItems();
    }

    /** Rebuilds the background row: BG1, BG2, the custom photo (if any), then Add. */
    private void refreshBackgroundItems() {
        List<BackgroundItem> items = new ArrayList<>();
        items.add(BackgroundItem.preset(BackgroundOption.BG1, R.drawable.bg1));
        items.add(BackgroundItem.preset(BackgroundOption.BG2, R.drawable.bg2));
        if (customBackgroundUri != null) {
            items.add(BackgroundItem.custom(customBackgroundUri));
        }
        items.add(BackgroundItem.addButton());

        backgroundAdapter.submitItems(items);
        backgroundAdapter.setSelected(backgroundOption);
    }

    /** Tapping the already-selected background deselects it, falling back to the chroma color. */
    private void selectBackground(BackgroundOption option) {
        backgroundOption = (backgroundOption == option) ? null : option;
        if (backgroundAdapter != null) {
            backgroundAdapter.setSelected(backgroundOption);
        }
    }

    private void refreshSmartConfigUi() {
        chipHeadLock.setChecked(headLockEnabled);
        chipRemoveBackground.setChecked(removeBackgroundEnabled);
        chipBlur.setChecked(blurEnabled);

        panelRemoveBackground.setVisibility(removeBackgroundEnabled ? View.VISIBLE : View.GONE);
        panelBlur.setVisibility(blurEnabled ? View.VISIBLE : View.GONE);

        seekChromaColor.setProgress(hueFromColor(chromaColor));
        chromaColorPreview.setBackgroundColor(chromaColor);
        if (backgroundAdapter != null) {
            refreshBackgroundItems();
        }

        seekBlurIntensity.setProgress(blurIntensity);
        tvBlurValue.setText(String.valueOf(blurIntensity));
    }

    private int hueFromColor(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        return Math.round(hsv[0]);
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void setupActionButtons(View view) {
        btnSave.setOnClickListener(v -> saveAndClose(view));

        btnCancel.setOnClickListener(v -> {
            contrastProgress = savedContrast;
            brightnessProgress = savedBrightness;
            saturationProgress = savedSaturation;
            isoValue = savedIso;
            wbMode = savedWbMode;
            wbPosition = savedWbPosition;
            headLockEnabled = savedHeadLock;
            removeBackgroundEnabled = savedRemoveBackground;
            chromaColor = savedChromaColor;
            backgroundOption = savedBackgroundOption;
            customBackgroundUri = savedCustomBackgroundUri;
            blurEnabled = savedBlurEnabled;
            blurIntensity = savedBlurIntensity;
            fpsValue = clampFps(savedFps);

            refreshSmartConfigUi();
            seekFps.setProgress(fpsValue - CameraHelper.MIN_FPS);
            tvFpsValue.setText(getString(R.string.fps_value_format, fpsValue));
            applyColorFilter();
            applyTargetFps();
            Toast.makeText(requireContext(), "Configuration Cancelled", Toast.LENGTH_SHORT).show();

            Navigation.findNavController(view).navigateUp();
        });

        btnReset.setOnClickListener(v -> {
            contrastProgress = SettingSharePreference.DEFAULT_VALUE;
            brightnessProgress = SettingSharePreference.DEFAULT_VALUE;
            saturationProgress = SettingSharePreference.DEFAULT_VALUE;
            isoValue = SettingSharePreference.DEFAULT_ISO;
            wbMode = SettingSharePreference.WB_MODE_MANUAL;
            wbPosition = SettingSharePreference.DEFAULT_WB_POSITION;
            headLockEnabled = false;
            removeBackgroundEnabled = false;
            chromaColor = SettingSharePreference.DEFAULT_CHROMA_COLOR;
            backgroundOption = null;
            customBackgroundUri = null;
            blurEnabled = false;
            blurIntensity = SettingSharePreference.DEFAULT_BLUR_INTENSITY;
            fpsValue = clampFps(SettingSharePreference.DEFAULT_FPS);

            seekContrast.setProgress(contrastProgress);
            seekBrightness.setProgress(brightnessProgress);
            seekSaturation.setProgress(saturationProgress);
            seekIso.setProgress(isoValue - SettingSharePreference.MIN_ISO);
            seekFps.setProgress(fpsValue - CameraHelper.MIN_FPS);
            tvContrastValue.setText(String.valueOf(contrastProgress));
            tvBrightnessValue.setText(String.valueOf(brightnessProgress));
            tvSaturationValue.setText(String.valueOf(saturationProgress));
            tvIsoValue.setText(getString(R.string.iso_value_format, isoValue));
            tvFpsValue.setText(getString(R.string.fps_value_format, fpsValue));
            syncWbUiToState();
            refreshSmartConfigUi();

            applyColorFilter();
            applyTargetFps();
        });
    }

    /** Writes every setting to disk, then leaves the screen only if that worked. */
    private void saveAndClose(View view) {
        boolean written = settingSharePreference.save(
                contrastProgress, brightnessProgress, saturationProgress, isoValue,
                wbMode, wbPosition, headLockEnabled, removeBackgroundEnabled, chromaColor,
                backgroundOption, customBackgroundUri, blurEnabled, blurIntensity, fpsValue);
        settingSharePreference.saveCameraFacing(useFrontCamera);

        if (!written) {
            Toast.makeText(requireContext(), "Could not save settings", Toast.LENGTH_LONG).show();
            return;
        }

        // Keep the snapshot in step so a later Cancel does not roll back what was saved.
        savedContrast = contrastProgress;
        savedBrightness = brightnessProgress;
        savedSaturation = saturationProgress;
        savedIso = isoValue;
        savedWbMode = wbMode;
        savedWbPosition = wbPosition;
        savedHeadLock = headLockEnabled;
        savedRemoveBackground = removeBackgroundEnabled;
        savedChromaColor = chromaColor;
        savedBackgroundOption = backgroundOption;
        savedCustomBackgroundUri = customBackgroundUri;
        savedBlurEnabled = blurEnabled;
        savedBlurIntensity = blurIntensity;
        savedFps = fpsValue;

        Toast.makeText(requireContext(), "Settings Saved Successfully", Toast.LENGTH_SHORT).show();
        Navigation.findNavController(view).navigateUp();
    }

    private void applyColorFilter() {
        if (previewView == null) {
            return;
        }

        Paint paint = ImageProcessor.buildFilterPaint(contrastProgress, brightnessProgress,
                saturationProgress, isoValue, wbPosition);
        previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (cameraHelper != null) {
            cameraHelper.stop();
        }
        if (analysisExecutor != null) {
            analysisExecutor.shutdown();
        }
        // Only the segmenter is released here: it is recreated on demand, while the
        // head-lock detector is shared process-wide and cannot be reopened.
        ImageProcessor.releaseSegmenter();
    }

    private abstract static class SimpleSeekBarListener implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}