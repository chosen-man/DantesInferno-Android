package com.dantesinferno.game;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import java.util.HashMap;
import java.util.Map;

public class SettingsActivity extends AppCompatActivity {

    private static final int REQUEST_CODE_DRIVER_ZIP = 2001;
    private static final int REQUEST_CODE_DLC_FILE = 2002;
    private static final int REQUEST_CODE_DLC_FOLDER = 2003;
    private static final int REQUEST_CODE_UPDATE_PATCH = 2004;

    // Driver & Debug Controls
    private SwitchCompat switchUseTurnip;
    private SwitchCompat switchTurboMode;
    private SwitchCompat switchDisableDebug;
    private SwitchCompat switchA6xxCompat;
    private Spinner spinnerRenderer;
    private SwitchCompat switchLowEndEffects;
    private SwitchCompat switchShowFps;
    private Spinner spinnerFpsOpacity;
    private TextView tvDriverStatus;
    private Button btnInstallDriverZip;
    private Button btnResetSystemDriver;

    // Virtual Controls
    private SwitchCompat switchVirtualController;
    private SwitchCompat switchAutoHideHud;
    private Spinner spinnerControllerOpacity;
    private SwitchCompat switchTouchCameraSwipe;
    private SeekBar seekbarCameraSensitivity;
    private TextView tvCameraSensitivityLabel;
    private Button btnResetHudLayout;

    // Profile, FPS Target, Language & Aspect
    private Spinner spinnerPerfProfile;
    private Spinner spinnerFpsLimit;
    private SwitchCompat switchBatteryGuard;
    private Spinner spinnerLauncherLanguage;
    private Spinner spinnerGameLanguage;
    private Spinner spinnerAspectRatio;
    private final Map<Spinner, Integer> spinnerLastPos = new HashMap<>();

    // Graphics Controls
    private Spinner spinnerResScale;
    private Spinner spinnerPresentEffect;
    private Spinner spinnerAnisotropic;
    private Spinner spinnerVulkanPresentMode;
    private SwitchCompat switchAsyncShaders;
    private Spinner spinnerShaderThreads;

    // DLC & Shader Cache
    private TextView tvDlcStatus;
    private TextView tvDlcCompatNote;
    private Button btnInstallDlcFile;
    private Button btnInstallDlcFolder;
    private Button btnManageDlcs;
    private TextView tvShaderCacheSize;
    private Button btnClearShaderCache;
    private Button btnApplyQuickSettings;
    private Button btnRestartApp;
    private Button btnCheckUpdates;

    // Track restart-required settings so toggling renderer/driver never leaves a stale process.
    private int initialRendererMode;
    private boolean mInitialUseTurnip;
    private boolean mInitialA6xxCompat;
    private String mInitialDriverName;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GameConfigManager.ensureDriverPreferencesMigrated(this);
        initialRendererMode = RendererSession.mode(this);
        mInitialUseTurnip = GameConfigManager.isTurnipEnabled(this);
        mInitialA6xxCompat = GameConfigManager.isA6xxCompatEnabled(this);
        mInitialDriverName = GameConfigManager.getDriverName(this);
        setContentView(R.layout.activity_settings);

        initViews();
        switchBatteryGuard = findViewById(R.id.battery_guard);
        android.content.SharedPreferences prefs = getSharedPreferences(MainActivity.PREF_NAME, MODE_PRIVATE);
        if (switchBatteryGuard != null) {
            switchBatteryGuard.setChecked(prefs.getBoolean("battery_guard", false));
            switchBatteryGuard.setOnCheckedChangeListener((button, checked) ->
                    prefs.edit().putBoolean("battery_guard", checked).apply());
        }
        setupProfileAndLanguageSection();
        setupDriverSection();
        setupVirtualControllerSection();
        setupGraphicsSection();
        setupDlcSection();
        setupCacheSection();
        android.widget.RadioGroup tabs = findViewById(R.id.settings_tabs);
        tabs.setOnCheckedChangeListener((group, id) -> {
            findViewById(R.id.page_performance).setVisibility(id == R.id.tab_performance ? View.VISIBLE : View.GONE);
            findViewById(R.id.page_graphics).setVisibility(id == R.id.tab_graphics ? View.VISIBLE : View.GONE);
            findViewById(R.id.page_controls).setVisibility(id == R.id.tab_controls ? View.VISIBLE : View.GONE);
            findViewById(R.id.page_storage).setVisibility(id == R.id.tab_storage ? View.VISIBLE : View.GONE);
            ((android.widget.ScrollView)findViewById(R.id.settings_scroll)).scrollTo(0, 0);
            if (id == R.id.tab_storage) {
                updateDlcStatusDisplay();
                updateShaderCacheDisplay();
            }
        });
        tabs.check(R.id.tab_performance);
    }

    private interface OnSpinnerChanged {
        void onChanged(int position);
    }

    private void setupGuardedSpinner(Spinner spinner, int arrayResId, int initialPosition, OnSpinnerChanged listener) {
        if (spinner == null) return;
        String[] items = getResources().getStringArray(arrayResId);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, items);
        spinner.setAdapter(adapter);
        int clamped = (items.length > 0) ? Math.max(0, Math.min(initialPosition, items.length - 1)) : 0;
        spinnerLastPos.put(spinner, clamped);
        spinner.setSelection(clamped, false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Integer prev = spinnerLastPos.get(spinner);
                if (prev != null && prev == position) return;
                spinnerLastPos.put(spinner, position);
                listener.onChanged(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void setSpinnerSelectionSilently(Spinner spinner, int position) {
        if (spinner == null) return;
        int count = (spinner.getAdapter() != null) ? spinner.getAdapter().getCount() : 0;
        int clamped = (count > 0) ? Math.max(0, Math.min(position, count - 1)) : 0;
        spinnerLastPos.put(spinner, clamped);
        spinner.setSelection(clamped, false);
    }

    private void saveAndExit(boolean showSavedToast) {
        GameConfigManager.saveTomlConfig(this);
        boolean nativeChanged = RendererSession.mode(this) != initialRendererMode;
        boolean driverChanged =
                (GameConfigManager.isTurnipEnabled(this) != mInitialUseTurnip) ||
                (GameConfigManager.isA6xxCompatEnabled(this) != mInitialA6xxCompat) ||
                !java.util.Objects.equals(GameConfigManager.getDriverName(this), mInitialDriverName);
        if (nativeChanged || (driverChanged && MainActivity.isSessionActive())) {
            Toast.makeText(this, R.string.restarting_clean_process, Toast.LENGTH_SHORT).show();
            RestartActivity.restart(this);
            return;
        }
        if (showSavedToast) {
            Toast.makeText(this, R.string.settings_saved_toast, Toast.LENGTH_SHORT).show();
        }
        finish();
    }

    @Override
    public void onBackPressed() {
        saveAndExit(false);
    }

    private void initViews() {
        View btnBack = findViewById(R.id.btn_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> saveAndExit(false));
        }

        switchUseTurnip = findViewById(R.id.switch_use_turnip);
        switchTurboMode = findViewById(R.id.switch_turbo_mode);
        switchDisableDebug = findViewById(R.id.switch_disable_debug);
        switchA6xxCompat = findViewById(R.id.switch_a6xx_compat);
        spinnerRenderer = findViewById(R.id.spinner_renderer);
        switchLowEndEffects = findViewById(R.id.switch_low_end_effects);
        switchShowFps = findViewById(R.id.switch_show_fps);
        spinnerFpsOpacity = findViewById(R.id.spinner_fps_opacity);
        tvDriverStatus = findViewById(R.id.tv_settings_driver_name);
        btnInstallDriverZip = findViewById(R.id.btn_install_driver_zip);
        btnResetSystemDriver = findViewById(R.id.btn_reset_system_driver);

        switchVirtualController = findViewById(R.id.switch_virtual_controller);
        switchAutoHideHud = findViewById(R.id.switch_auto_hide_hud);
        spinnerControllerOpacity = findViewById(R.id.spinner_controller_opacity);
        switchTouchCameraSwipe = findViewById(R.id.switch_touch_camera_swipe);
        seekbarCameraSensitivity = findViewById(R.id.seekbar_camera_sensitivity);
        tvCameraSensitivityLabel = findViewById(R.id.tv_camera_sensitivity_label);
        btnResetHudLayout = findViewById(R.id.btn_reset_hud_layout);

        spinnerPerfProfile = findViewById(R.id.spinner_perf_profile);
        spinnerFpsLimit = findViewById(R.id.spinner_fps_limit);
        spinnerLauncherLanguage = findViewById(R.id.spinner_launcher_language);
        spinnerGameLanguage = findViewById(R.id.spinner_game_language);
        spinnerAspectRatio = findViewById(R.id.spinner_aspect_ratio);

        spinnerResScale = findViewById(R.id.spinner_resolution_scale);
        spinnerPresentEffect = findViewById(R.id.spinner_present_effect);
        spinnerAnisotropic = findViewById(R.id.spinner_anisotropic);
        spinnerVulkanPresentMode = findViewById(R.id.spinner_vulkan_present_mode);
        switchAsyncShaders = findViewById(R.id.switch_async_shaders);
        spinnerShaderThreads = findViewById(R.id.spinner_shader_threads);

        tvDlcStatus = findViewById(R.id.tv_dlc_status);
        tvDlcCompatNote = findViewById(R.id.tv_dlc_compat_note);
        btnInstallDlcFile = findViewById(R.id.btn_install_dlc_file);
        btnInstallDlcFolder = findViewById(R.id.btn_install_dlc_folder);
        btnManageDlcs = findViewById(R.id.btn_manage_dlcs);
        tvShaderCacheSize = findViewById(R.id.tv_shader_cache_size);
        btnClearShaderCache = findViewById(R.id.btn_clear_shader_cache);
        btnApplyQuickSettings = findViewById(R.id.btn_apply_quick_settings);
        btnRestartApp = findViewById(R.id.btn_restart_app);
        btnCheckUpdates = findViewById(R.id.btn_check_updates);

        if (btnCheckUpdates != null) {
            btnCheckUpdates.setOnClickListener(v -> AppUpdater.checkAndPromptUpdate(this, true));
        }

        if (btnRestartApp != null) {
            btnRestartApp.setOnClickListener(v -> {
                GameConfigManager.saveTomlConfig(this);
                Toast.makeText(this, R.string.restarting_clean_process, Toast.LENGTH_SHORT).show();
                RestartActivity.restart(this);
            });
        }
    }

    private void setupProfileAndLanguageSection() {
        setupGuardedSpinner(spinnerPerfProfile, R.array.perf_profile_options,
            GameConfigManager.getPerfProfileIdx(this), this::applyProfile);
        findViewById(R.id.restore_profile).setOnClickListener(v ->
                applyProfile(spinnerPerfProfile.getSelectedItemPosition()));

        setupGuardedSpinner(spinnerFpsLimit, R.array.fps_limit_options,
            GameConfigManager.getFpsLimitIdx(this),
            position -> GameConfigManager.setFpsLimitIdx(SettingsActivity.this, position));

        setupGuardedSpinner(spinnerLauncherLanguage, R.array.launcher_language_options,
            LocaleHelper.indexForLanguage(LocaleHelper.getSelectedLanguage(this)),
            position -> {
                String current = LocaleHelper.getSelectedLanguage(SettingsActivity.this);
                String chosen = LocaleHelper.languageForIndex(position);
                if (!chosen.equals(current)) {
                    LocaleHelper.setSelectedLanguage(SettingsActivity.this, chosen);
                    recreate();
                }
            });

        setupGuardedSpinner(spinnerGameLanguage, R.array.game_language_options,
            GameConfigManager.getGameLanguageIdx(this),
            position -> GameConfigManager.setGameLanguageIdx(SettingsActivity.this, position));

        setupGuardedSpinner(spinnerAspectRatio, R.array.aspect_ratio_options,
            GameConfigManager.getAspectRatioIdx(this),
            position -> GameConfigManager.setAspectRatioIdx(SettingsActivity.this, position));
    }

    private void applyProfile(int position) {
        GameConfigManager.applyPerfProfileDefaults(SettingsActivity.this, position);
        setSpinnerSelectionSilently(spinnerFpsLimit, GameConfigManager.getFpsLimitIdx(SettingsActivity.this));
        setSpinnerSelectionSilently(spinnerResScale, GameConfigManager.getResolutionScaleIdx(SettingsActivity.this));
        setSpinnerSelectionSilently(spinnerAnisotropic, GameConfigManager.getAnisotropicIdx(SettingsActivity.this));
        setSpinnerSelectionSilently(spinnerPresentEffect, GameConfigManager.getPresentEffectIdx(SettingsActivity.this));
        setSpinnerSelectionSilently(spinnerShaderThreads, GameConfigManager.getPipelineThreadsIdx(SettingsActivity.this));
        if (switchTurboMode != null) switchTurboMode.setChecked(GameConfigManager.isTurboEnabled(SettingsActivity.this));
        if (switchAsyncShaders != null) switchAsyncShaders.setChecked(GameConfigManager.isAsyncShadersEnabled(SettingsActivity.this));
        if (switchBatteryGuard != null) switchBatteryGuard.setChecked(false);
    }

    private void setupDriverSection() {
        boolean useTurnip = GameConfigManager.isTurnipEnabled(this);
        boolean turbo = GameConfigManager.isTurboEnabled(this);
        boolean disableDebug = GameConfigManager.isDisableDebug(this);
        boolean a6xxCompat = GameConfigManager.isA6xxCompatEnabled(this);

        if (switchUseTurnip != null) {
            switchUseTurnip.setChecked(useTurnip);
            switchUseTurnip.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setTurnipEnabled(this, isChecked);
                if (isChecked) {
                    GameConfigManager.markTurnipLaunchInProgress(this, false);
                    boolean allowTurbo = BootPolicy.allowAdrenoTurbo(
                            true, GameConfigManager.getDriverName(this), GameConfigManager.isMediaTek());
                    GameConfigManager.setTurboEnabled(this, allowTurbo);
                    if (switchTurboMode != null) switchTurboMode.setChecked(allowTurbo);
                } else {
                    GameConfigManager.setTurboEnabled(this, false);
                    if (switchTurboMode != null) switchTurboMode.setChecked(false);
                }
                updateDriverStatusText();
                int msgRes = isChecked ? R.string.driver_turnip_enabled : R.string.driver_system_enabled;
                Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show();
            });
        }

        if (switchTurboMode != null) {
            switchTurboMode.setChecked(turbo);
            switchTurboMode.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setTurboEnabled(this, isChecked);
            });
        }

        if (switchDisableDebug != null) {
            switchDisableDebug.setChecked(disableDebug);
            switchDisableDebug.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setDisableDebug(this, isChecked);
            });
        }

        if (switchA6xxCompat != null) {
            switchA6xxCompat.setChecked(a6xxCompat);
            switchA6xxCompat.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setA6xxCompatEnabled(this, isChecked);
                updateDriverStatusText();
                int msgRes = isChecked
                    ? R.string.a6xx_compat_enabled
                    : R.string.a6xx_compat_disabled;
                Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show();
            });
        }

        setupGuardedSpinner(spinnerRenderer, R.array.renderer_modes, initialRendererMode, mode -> {
            GameConfigManager.setRendererMode(this, mode);
            GameConfigManager.saveTomlConfig(this);
            updateRendererInfo();
        });
        updateRendererInfo();
        SwitchCompat rescue = findViewById(R.id.renderer_rescue);
        rescue.setChecked(RendererSession.prefs(this).getBoolean(RendererSession.RESCUE, false));
        rescue.setOnCheckedChangeListener((v, checked) ->
                RendererSession.prefs(this).edit().putBoolean(RendererSession.RESCUE, checked).apply());

        if (switchLowEndEffects != null) {
            switchLowEndEffects.setChecked(GameConfigManager.isLowEndEffectsEnabled(this));
            switchLowEndEffects.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setLowEndEffectsEnabled(this, isChecked);
                GameConfigManager.saveTomlConfig(this);
                int msgRes = isChecked
                    ? R.string.low_end_effects_enabled_toast
                    : R.string.low_end_effects_disabled_toast;
                Toast.makeText(this, msgRes, Toast.LENGTH_LONG).show();
            });
        }

        if (switchShowFps != null) {
            switchShowFps.setChecked(GameConfigManager.isShowFpsEnabled(this));
            switchShowFps.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setShowFpsEnabled(this, isChecked);
                if (spinnerFpsOpacity != null) spinnerFpsOpacity.setEnabled(isChecked);
            });
        }

        if (spinnerFpsOpacity != null) {
            int currentFpsOp = GameConfigManager.getFpsOpacity(this);
            int fpsOpPos = (currentFpsOp == 100) ? 1 : (currentFpsOp == 60 ? 2 : (currentFpsOp == 35 ? 3 : 0));
            setupGuardedSpinner(spinnerFpsOpacity, R.array.fps_opacity_options, fpsOpPos, position -> {
                int op = (position == 1) ? 100 : (position == 2 ? 60 : (position == 3 ? 35 : 90));
                GameConfigManager.setFpsOpacity(SettingsActivity.this, op);
            });
            spinnerFpsOpacity.setEnabled(GameConfigManager.isShowFpsEnabled(this));
        }

        if (btnInstallDriverZip != null) {
            btnInstallDriverZip.setOnClickListener(v -> launchDriverPicker());
        }

        if (btnResetSystemDriver != null) {
            btnResetSystemDriver.setOnClickListener(v -> {
                GameConfigManager.setTurnipEnabled(this, false);
                GameConfigManager.markTurnipLaunchInProgress(this, false);
                if (switchUseTurnip != null) switchUseTurnip.setChecked(false);
                updateDriverStatusText();
                Toast.makeText(this, R.string.system_driver_restored, Toast.LENGTH_SHORT).show();
            });
        }

        updateDriverStatusText();
    }

    private void updateDriverStatusText() {
        if (tvDriverStatus == null) return;
        tvDriverStatus.setText(GameConfigManager.getActiveDriverDescription(this));
        boolean active = GameConfigManager.isTurnipEnabled(this) && GameConfigManager.hasCustomDriverInstalled(this);
        tvDriverStatus.setTextColor(active ? 0xFF7EE787 : 0xFF8B949E);
    }

    private void launchDriverPicker() {
        Toast.makeText(this, R.string.select_driver_zip_toast, Toast.LENGTH_LONG).show();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQUEST_CODE_DRIVER_ZIP);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_UPDATE_PATCH) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null)
                importUpdatePatch(data.getData());
            return;
        }
        if (requestCode == REQUEST_CODE_DRIVER_ZIP && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            Toast.makeText(this, R.string.extracting_driver_package, Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    String driverName = GameConfigManager.extractDriverZip(this, uri);
                    runOnUiThread(() -> {
                        if (driverName != null) {
                            if (switchUseTurnip != null) switchUseTurnip.setChecked(true);
                            if (switchTurboMode != null) switchTurboMode.setChecked(GameConfigManager.isTurboEnabled(this));
                            updateDriverStatusText();
                            Toast.makeText(this, getString(R.string.driver_installed_success, driverName), Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(this, R.string.no_vulkan_lib_found, Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        Toast.makeText(this, getString(R.string.error_extracting_driver, e.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        } else if (requestCode == REQUEST_CODE_DLC_FILE && resultCode == Activity.RESULT_OK && data != null) {
            final java.util.List<Uri> uris = new java.util.ArrayList<>();
            if (data.getClipData() != null) {
                int count = data.getClipData().getItemCount();
                for (int i = 0; i < count; i++) {
                    Uri u = data.getClipData().getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) {
                Toast.makeText(this, R.string.dlc_installing_toast, Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    DlcManager.ImportResult agg = new DlcManager.ImportResult();
                    for (Uri u : uris) {
                        agg.merge(DlcManager.importFromUri(getApplicationContext(), u));
                    }
                    if (agg.totalSuccess() > 0) {
                        GameConfigManager.saveTomlConfig(getApplicationContext());
                    }
                    runOnUiThread(() -> onDlcImportComplete(agg));
                }, "DlcFileImport").start();
            }
        } else if (requestCode == REQUEST_CODE_DLC_FOLDER && resultCode == Activity.RESULT_OK
                && data != null && data.getData() != null) {
            final Uri treeUri = data.getData();
            Toast.makeText(this, R.string.dlc_installing_toast, Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                DlcManager.ImportResult res = DlcManager.importFromTreeUri(getApplicationContext(), treeUri);
                if (res.totalSuccess() > 0) {
                    GameConfigManager.saveTomlConfig(getApplicationContext());
                }
                runOnUiThread(() -> onDlcImportComplete(res));
            }, "DlcFolderImport").start();
        }
    }

    private void updateRendererInfo() {
        RendererPolicy device = RendererSession.hardware(this);
        TextView info = findViewById(R.id.renderer_advice);
        String gpu = device.gpu.isEmpty() ? getString(R.string.renderer_unknown) : device.gpu;
        String advice = getString(R.string.renderer_advice, RendererSession.soc(), gpu,
                RendererSession.label(this, device.recommended), device.edge);
        if (device.experimental) advice += "\n" + getString(R.string.renderer_experimental);
        int active = MainActivity.activeRenderer();
        int last = RendererSession.last(this);
        if (active > 0 || last > 0) {
            advice += "\n" + getString(active > 0 ? R.string.renderer_active : R.string.renderer_last,
                    RendererSession.label(this, active > 0 ? active : last));
        }
        info.setText(advice);
        if (switchLowEndEffects != null)
            switchLowEndEffects.setEnabled(active == RendererPolicy.NATIVE ||
                    RendererSession.mode(this) != RendererPolicy.XENOS);
    }

    private void importUpdatePatch(Uri uri) {
        if (MainActivity.isSessionActive()) {
            Toast.makeText(this, R.string.patch_running, Toast.LENGTH_LONG).show();
            return;
        }
        Context app = getApplicationContext();
        new Thread(() -> {
            int message;
            try (java.io.InputStream input = app.getContentResolver().openInputStream(uri)) {
                PatchImport.Result result = PatchImport.install(GameConfigManager.getGameDir(app), input);
                message = result == PatchImport.Result.INSTALLED ? R.string.patch_added :
                        result == PatchImport.Result.EXISTS ? R.string.patch_exists : R.string.patch_mismatch;
            } catch (java.io.IOException | RuntimeException e) {
                message = R.string.patch_failed;
            }
            final int text = message;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                updateDlcStatusDisplay();
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.patch_select).setMessage(text)
                        .setPositiveButton(android.R.string.ok, null).show();
            });
        }, "ImportUpdatePatch").start();
    }

    private void setupDlcSection() {
        findViewById(R.id.btn_update_patch).setOnClickListener(v -> {
            if (MainActivity.isSessionActive()) {
                Toast.makeText(this, R.string.patch_running, Toast.LENGTH_LONG).show();
                return;
            }
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.patch_select).setMessage(R.string.patch_guide)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_CODE_UPDATE_PATCH))
                    .show();
        });
        if (btnInstallDlcFile != null) {
            btnInstallDlcFile.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(intent, REQUEST_CODE_DLC_FILE);
            });
        }
        if (btnInstallDlcFolder != null) {
            btnInstallDlcFolder.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                startActivityForResult(intent, REQUEST_CODE_DLC_FOLDER);
            });
        }
        if (btnManageDlcs != null) {
            btnManageDlcs.setOnClickListener(v -> showManageDlcsDialog());
        }
    }

    private int dlcRequest;

    private void updateDlcStatusDisplay() {
        if (tvDlcStatus == null) return;
        final int request = ++dlcRequest;
        new Thread(() -> {
            java.io.File storage = GameConfigManager.getStorageDir(getApplicationContext());
            java.io.File userData = GameConfigManager.getUserDataDir(getApplicationContext());
            java.util.List<DlcManager.InstalledDlc> list = DlcManager.listInstalledDlcs(storage, userData);
            XexInspector.Result xex = XexInspector.inspectDirectory(GameConfigManager.getGameDir(getApplicationContext()));
            final boolean isTu2 = xex != null && xex.useTu2Engine();
            runOnUiThread(() -> {
                if (request != dlcRequest || isDestroyed() || isFinishing()) return;
                if (list.isEmpty()) {
                    tvDlcStatus.setText(R.string.dlc_status_none);
                    tvDlcStatus.setTextColor(0xFF8B949E);
                } else {
                    StringBuilder names = new StringBuilder();
                    int shown = Math.min(list.size(), 4);
                    for (int i = 0; i < shown; i++) {
                        if (i > 0) names.append(", ");
                        names.append(list.get(i).displayName);
                    }
                    if (list.size() > shown) {
                        names.append(" (+").append(list.size() - shown).append(")");
                    }
                    tvDlcStatus.setText(getString(R.string.dlc_status_installed, list.size(), names.toString()));
                    tvDlcStatus.setTextColor(0xFF7EE787);
                }
                if (tvDlcCompatNote != null) {
                    tvDlcCompatNote.setText(isTu2 ? R.string.dlc_compat_tu2_ready : R.string.dlc_compat_tu2_note);
                }
                if (btnManageDlcs != null) {
                    btnManageDlcs.setEnabled(!list.isEmpty());
                }
            });
        }, "DlcStatusScan").start();
    }

    private void onDlcImportComplete(DlcManager.ImportResult res) {
        if (isDestroyed() || isFinishing()) return;
        updateDlcStatusDisplay();
        if (res.totalSuccess() > 0) {
            StringBuilder names = new StringBuilder();
            int shown = Math.min(res.installedNames.size(), 3);
            for (int i = 0; i < shown; i++) {
                if (i > 0) names.append(", ");
                names.append(res.installedNames.get(i));
            }
            if (res.installedNames.size() > shown) {
                names.append(" (+").append(res.installedNames.size() - shown).append(")");
            }
            Toast.makeText(this,
                    getString(R.string.dlc_install_success, res.totalSuccess(), names.toString()),
                    Toast.LENGTH_LONG).show();
        } else {
            String detail = res.errors.isEmpty() ? getString(R.string.dlc_none_found) : res.errors.get(0);
            if (res.errors.stream().anyMatch(s -> s.contains("Title Update package"))) {
                new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.tu_package_title)
                    .setMessage(R.string.tu_package_help)
                    .setPositiveButton(android.R.string.ok, null).show();
                return;
            }
            Toast.makeText(this, getString(R.string.dlc_install_failed, detail), Toast.LENGTH_LONG).show();
        }
    }

    private void showManageDlcsDialog() {
        new Thread(() -> {
            java.io.File storage = GameConfigManager.getStorageDir(getApplicationContext());
            java.io.File userData = GameConfigManager.getUserDataDir(getApplicationContext());
            java.util.List<DlcManager.InstalledDlc> list = DlcManager.listInstalledDlcs(storage, userData);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (list.isEmpty()) {
                    Toast.makeText(this, R.string.dlc_status_none, Toast.LENGTH_SHORT).show();
                    return;
                }
                CharSequence[] items = new CharSequence[list.size()];
                for (int i = 0; i < list.size(); i++) {
                    DlcManager.InstalledDlc d = list.get(i);
                    items[i] = d.displayName + " (" + DlcManager.formatSizeMb(d.sizeBytes) + ")";
                }
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.dlc_manage_dialog_title)
                        .setItems(items, (dialog, which) -> {
                            DlcManager.InstalledDlc target = list.get(which);
                            new androidx.appcompat.app.AlertDialog.Builder(this)
                                    .setTitle(R.string.dlc_remove_confirm_title)
                                    .setMessage(getString(R.string.dlc_remove_confirm_msg, target.displayName))
                                    .setPositiveButton(R.string.dlc_remove_btn, (d2, w2) -> {
                                        new Thread(() -> {
                                            DlcManager.removeDlc(storage, userData, target.contentId);
                                            GameConfigManager.saveTomlConfig(getApplicationContext());
                                            runOnUiThread(() -> {
                                                updateDlcStatusDisplay();
                                                Toast.makeText(this,
                                                        getString(R.string.dlc_removed_toast, target.displayName),
                                                        Toast.LENGTH_SHORT).show();
                                            });
                                        }, "DlcRemoveOne").start();
                                    })
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show();
                        })
                        .setNeutralButton(R.string.dlc_remove_all_btn, (dialog, which) -> {
                            new Thread(() -> {
                                int count = DlcManager.removeAllDlcs(storage, userData);
                                GameConfigManager.saveTomlConfig(getApplicationContext());
                                runOnUiThread(() -> {
                                    updateDlcStatusDisplay();
                                    Toast.makeText(this,
                                            getString(R.string.dlc_removed_all_toast, count),
                                            Toast.LENGTH_SHORT).show();
                                });
                            }, "DlcRemoveAll").start();
                        })
                        .setNegativeButton(android.R.string.ok, null)
                        .show();
            });
        }, "DlcListDialog").start();
    }

    private void setupVirtualControllerSection() {
        if (switchVirtualController != null) {
            boolean showVc = GameConfigManager.isShowVirtualController(this);
            switchVirtualController.setChecked(showVc);
            switchVirtualController.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setShowVirtualController(this, isChecked);
            });
        }

        if (switchAutoHideHud != null) {
            switchAutoHideHud.setChecked(GameConfigManager.isAutoHideHudEnabled(this));
            switchAutoHideHud.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setAutoHideHudEnabled(this, isChecked);
            });
        }

        if (spinnerControllerOpacity != null) {
            int currentOp = GameConfigManager.getControllerOpacity(this);
            int ctrlOpPos = (currentOp == 100) ? 1 : (currentOp == 50 ? 2 : (currentOp == 25 ? 3 : 0));
            setupGuardedSpinner(spinnerControllerOpacity, R.array.controller_opacity_options, ctrlOpPos, position -> {
                int op = (position == 1) ? 100 : (position == 2 ? 50 : (position == 3 ? 25 : 70));
                GameConfigManager.setControllerOpacity(SettingsActivity.this, op);
            });
        }

        if (switchTouchCameraSwipe != null) {
            switchTouchCameraSwipe.setChecked(GameConfigManager.isTouchCameraSwipeEnabled(this));
            switchTouchCameraSwipe.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setTouchCameraSwipeEnabled(this, isChecked);
            });
        }

        if (seekbarCameraSensitivity != null) {
            int sens = GameConfigManager.getCameraSensitivity(this);
            seekbarCameraSensitivity.setProgress(Math.max(0, Math.min(250, sens - 50)));
            if (tvCameraSensitivityLabel != null) {
                tvCameraSensitivityLabel.setText(getString(R.string.label_camera_sensitivity, sens));
            }
            seekbarCameraSensitivity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    int val = progress + 50;
                    if (tvCameraSensitivityLabel != null) {
                        tvCameraSensitivityLabel.setText(getString(R.string.label_camera_sensitivity, val));
                    }
                    if (fromUser) {
                        GameConfigManager.setCameraSensitivity(SettingsActivity.this, val);
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
        }

        if (btnResetHudLayout != null) {
            btnResetHudLayout.setOnClickListener(v -> {
                GameConfigManager.resetAllHudTransforms(this);
                Toast.makeText(this, R.string.hud_layout_reset_toast, Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void setupGraphicsSection() {
        // Resolution Scale Spinner
        setupGuardedSpinner(spinnerResScale, R.array.resolution_scale_options,
            GameConfigManager.getResolutionScaleIdx(this),
            position -> GameConfigManager.setResolutionScaleIdx(SettingsActivity.this, position));

        // Present Effect / Upscaler Spinner
        setupGuardedSpinner(spinnerPresentEffect, R.array.present_effect_options,
            GameConfigManager.getPresentEffectIdx(this),
            position -> GameConfigManager.setPresentEffectIdx(SettingsActivity.this, position));

        // Anisotropic Texture Filtering Spinner
        setupGuardedSpinner(spinnerAnisotropic, R.array.anisotropic_options,
            GameConfigManager.getAnisotropicIdx(this),
            position -> GameConfigManager.setAnisotropicIdx(SettingsActivity.this, position));

        // Vulkan Present Mode Spinner
        setupGuardedSpinner(spinnerVulkanPresentMode, R.array.vulkan_present_mode_options,
            GameConfigManager.getVulkanPresentModeIdx(this),
            position -> GameConfigManager.setVulkanPresentModeIdx(SettingsActivity.this, position));

        // Async Shader Compilation Switch
        if (switchAsyncShaders != null) {
            boolean asyncShaders = GameConfigManager.isAsyncShadersEnabled(this);
            switchAsyncShaders.setChecked(asyncShaders);
            switchAsyncShaders.setOnCheckedChangeListener((bv, isChecked) -> {
                GameConfigManager.setAsyncShadersEnabled(this, isChecked);
            });
        }

        // Pipeline Threads Spinner
        setupGuardedSpinner(spinnerShaderThreads, R.array.shader_threads_options,
            GameConfigManager.getPipelineThreadsIdx(this),
            position -> GameConfigManager.setPipelineThreadsIdx(SettingsActivity.this, position));
    }

    private void setupCacheSection() {
        if (btnClearShaderCache != null) {
            btnClearShaderCache.setOnClickListener(v -> {
                GameConfigManager.clearCache(this);
                updateShaderCacheDisplay();
                Toast.makeText(this, R.string.cache_cleared_toast, Toast.LENGTH_SHORT).show();
            });
        }

        if (btnApplyQuickSettings != null) {
            btnApplyQuickSettings.setOnClickListener(v -> saveAndExit(true));
        }

    }

    private int cacheRequest;

    private void updateShaderCacheDisplay() {
        if (tvShaderCacheSize == null) return;
        final int request = ++cacheRequest;
        new Thread(() -> {
            long bytes = GameConfigManager.getCacheSizeBytes(getApplicationContext());
            runOnUiThread(() -> {
                if (request == cacheRequest && !isDestroyed() && !isFinishing()) {
                    tvShaderCacheSize.setText(getString(R.string.cache_size_format, bytes / (1024.0 * 1024)));
                }
            });
        }, "ShaderCacheSize").start();
    }
}
