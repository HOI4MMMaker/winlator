package com.winlator.cmod.hoi4;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.winlator.cmod.R;
import com.winlator.cmod.container.Container;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Our launcher screen: engine status, installed versions, install/play and
 * control-mode selection.
 */
public class Hoi4LauncherActivity extends AppCompatActivity {
    private Hoi4Prefs prefs;
    private Container container;
    private Hoi4Version activeVersion;
    private List<Hoi4Version> versions = Collections.emptyList();

    private TextView tvEngineStatus;
    private TextView tvContainerStatus;
    private TextView tvGameStatus;
    private TextView tvActiveVersion;
    private TextView tvStatus;
    private TextView tvModeHint;
    private TextView tvWineStatus;
    private TextView tvDriverStatus;
    private TextView tvModsStatus;
    private TextView tvSettingsStatus;
    private TextView tvDlcsStatus;
    private TextView tvUpdate;
    private TextView tvAppVersion;
    private TextView tvCrashHint;
    private Button btnEngine;
    private Button btnPlay;
    private Button btnInstall;
    private Button btnWine;
    private Button btnWineInstall;
    private Button btnDriver;
    private Button btnMods;
    private Button btnDlcs;
    private Button btnGameSettings;
    private Button btnAdvanced;
    private Button btnUpdate;
    private Button btnCheckUpdate;
    private Button btnSendLogs;
    private Button btnEula;
    private ProgressBar pbStatus;
    private ProgressBar pbUpdate;
    private RadioGroup rgControls;
    private LinearLayout llVersions;
    private LinearLayout llAdvanced;
    private LinearLayout llUpdate;

    private boolean busy;
    private boolean updatingRadio;
    private boolean advancedVisible;
    private boolean updateDownloading;
    private boolean reportBuilding;
    private Hoi4UpdateMeta.Info pendingUpdate;
    private File downloadedUpdate;
    private boolean smartInstall;
    private String driverUnpacking = "";
    private AlertDialog downloadProgressDialog;
    private boolean choosingCancel;
    private Hoi4Download.State lastDownloadState;
    private String pendingModName;

    private final Handler hangHandler = new Handler(Looper.getMainLooper());
    private Runnable hangCheck;
    private boolean pendingHang;

    private final Hoi4Download.Listener downloadListener = this::onDownloadStatus;

    private final ActivityResultLauncher<String[]> openArchive =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onArchivePicked);
    private final ActivityResultLauncher<Uri> openTree =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), this::onTreePicked);
    private final ActivityResultLauncher<String[]> openWinePackage =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onWinePicked);
    private final ActivityResultLauncher<String[]> openModPackage =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onModPicked);
    private final ActivityResultLauncher<Uri> openModFolder =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), this::onModFolderPicked);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hoi4_launcher);

        prefs = new Hoi4Prefs(this);
        tvEngineStatus = findViewById(R.id.tvEngineStatus);
        tvContainerStatus = findViewById(R.id.tvContainerStatus);
        tvGameStatus = findViewById(R.id.tvGameStatus);
        tvActiveVersion = findViewById(R.id.tvActiveVersion);
        tvStatus = findViewById(R.id.tvStatus);
        tvModeHint = findViewById(R.id.tvModeHint);
        tvWineStatus = findViewById(R.id.tvWineStatus);
        tvDriverStatus = findViewById(R.id.tvDriverStatus);
        tvModsStatus = findViewById(R.id.tvModsStatus);
        tvSettingsStatus = findViewById(R.id.tvSettingsStatus);
        tvDlcsStatus = findViewById(R.id.tvDlcsStatus);
        tvUpdate = findViewById(R.id.tvUpdate);
        tvAppVersion = findViewById(R.id.tvAppVersion);
        tvCrashHint = findViewById(R.id.tvCrashHint);
        btnEngine = findViewById(R.id.btnEngine);
        btnPlay = findViewById(R.id.btnPlay);
        btnInstall = findViewById(R.id.btnInstall);
        btnWine = findViewById(R.id.btnWine);
        btnWineInstall = findViewById(R.id.btnWineInstall);
        btnDriver = findViewById(R.id.btnDriver);
        btnMods = findViewById(R.id.btnMods);
        btnDlcs = findViewById(R.id.btnDlcs);
        btnGameSettings = findViewById(R.id.btnGameSettings);
        btnAdvanced = findViewById(R.id.btnAdvanced);
        btnUpdate = findViewById(R.id.btnUpdate);
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate);
        btnSendLogs = findViewById(R.id.btnSendLogs);
        btnEula = findViewById(R.id.btnEula);
        pbStatus = findViewById(R.id.pbStatus);
        pbUpdate = findViewById(R.id.pbUpdate);
        rgControls = findViewById(R.id.rgControls);
        llVersions = findViewById(R.id.llVersions);
        llAdvanced = findViewById(R.id.llAdvanced);
        llUpdate = findViewById(R.id.llUpdate);

        btnEngine.setOnClickListener(v -> installEngine());
        btnInstall.setOnClickListener(v -> chooseSource());
        btnPlay.setOnClickListener(v -> onMainButton());
        btnWine.setOnClickListener(v -> chooseWine());
        btnWineInstall.setOnClickListener(v -> installWine());
        btnDriver.setOnClickListener(v -> chooseDriver());
        btnMods.setOnClickListener(v -> chooseMods());
        btnDlcs.setOnClickListener(v -> showDlcDialog());
        btnGameSettings.setOnClickListener(v -> chooseGameSettings());
        btnAdvanced.setOnClickListener(v -> toggleAdvanced());
        btnUpdate.setOnClickListener(v -> installUpdate());
        btnCheckUpdate.setOnClickListener(v -> checkUpdates(true));
        btnSendLogs.setOnClickListener(v -> sendLogs());
        btnEula.setOnClickListener(v -> showEula(false));
        tvCrashHint.setOnClickListener(v -> sendLogs());
        findViewById(R.id.btnWinlator).setOnClickListener(
                v -> Hoi4Installer.openWinlatorSettings(this));

        String appVersion = "";
        try {
            appVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        tvAppVersion.setText(getString(R.string.hoi4_app_version, appVersion));

        rgControls.setOnCheckedChangeListener((group, checkedId) -> {
            if (updatingRadio) return;
            int mode;
            if (checkedId == R.id.rbJoystick) mode = Hoi4Controls.JOYSTICK;
            else if (checkedId == R.id.rbTwoFingers) mode = Hoi4Controls.TWO_FINGERS;
            else if (checkedId == R.id.rbEdge) mode = Hoi4Controls.EDGE_HOLD;
            else mode = Hoi4Prefs.MODE_UNSET;
            prefs.setControlMode(mode);
            updateModeHint();
        });

        refresh();
        checkUpdates(false);
        maybeSendCrashReport();
        maybeShowEula();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        maybeHandleHangReturn();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Hoi4Download.get().addListener(downloadListener);
        Hoi4Download.Status status = Hoi4Download.get().getStatus();
        if (status == null) return;
        if (isDownloadActive(status.state)) {
            showDownloadProgress(downloadTitle(status), status);
        } else if (status.state != lastDownloadState) {
            onDownloadStatus(status);
        }
    }

    @Override
    protected void onStop() {
        Hoi4Download.get().removeListener(downloadListener);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        Hoi4Download.get().removeListener(downloadListener);
        if (hangCheck != null) hangHandler.removeCallbacks(hangCheck);
        dismissDownloadProgress();
        super.onDestroy();
    }

    private void refresh() {
        boolean engine = Hoi4Installer.isEngineReady(this);
        container = Hoi4Installer.findContainer(this);

        Hoi4Versions registry = container == null ? null : new Hoi4Versions(this, container);
        if (registry != null) {
            final Hoi4Versions cleanupRegistry = registry;
            new Thread(() -> cleanupRegistry.cleanupStaging(3_600_000L)).start();
        }
        versions = registry == null ? Collections.emptyList() : registry.list();
        activeVersion = registry == null ? null : registry.getActive(prefs);

        tvEngineStatus.setText(getString(R.string.hoi4_engine) + ": "
                + getString(engine ? R.string.hoi4_ready : R.string.hoi4_missing));
        tvEngineStatus.setTextColor(getColor(engine ? R.color.hoi4_green : R.color.hoi4_red));

        tvContainerStatus.setText(getString(R.string.hoi4_container) + ": "
                + getString(container != null ? R.string.hoi4_ready : R.string.hoi4_missing));
        tvContainerStatus.setTextColor(getColor(container != null
                ? R.color.hoi4_green : R.color.hoi4_text_dim));

        if (versions.isEmpty()) {
            tvGameStatus.setText(R.string.hoi4_not_installed);
            tvGameStatus.setTextColor(getColor(R.color.hoi4_text));
        } else if (activeVersion == null) {
            tvGameStatus.setText(R.string.hoi4_choose_version);
            tvGameStatus.setTextColor(getColor(R.color.hoi4_text));
        } else {
            boolean ready = engine && container != null && activeVersion != null
                    && Hoi4Components.isWineInstalled(this,
                    Hoi4Components.selectedWine(this));
            tvGameStatus.setText(ready ? R.string.hoi4_ready_to_play : R.string.hoi4_needs_setup);
            tvGameStatus.setTextColor(getColor(ready ? R.color.hoi4_green : R.color.hoi4_text));
        }

        if (activeVersion == null) {
            tvActiveVersion.setText(R.string.hoi4_install_hint);
        } else {
            String meta = activeVersion.getDisplayMeta();
            tvActiveVersion.setText(meta.isEmpty()
                    ? activeVersion.getName()
                    : activeVersion.getName() + " · " + meta);
        }

        updateComponents();
        updateMods();
        updateDlcs();

        boolean wineReady = Hoi4Components.isWineInstalled(this, Hoi4Components.selectedWine(this));
        boolean ready = engine && wineReady && container != null && activeVersion != null;
        btnEngine.setVisibility(engine ? View.GONE : View.VISIBLE);
        btnEngine.setEnabled(!busy);
        btnInstall.setEnabled(!busy && engine && wineReady);
        btnPlay.setEnabled(!busy);
        btnPlay.setText(ready ? R.string.hoi4_play : R.string.hoi4_install_everything);
        btnDlcs.setEnabled(!busy && activeVersion != null);

        rebuildVersionRows();
        syncRadio();
        updateModeHint();
        boolean showHint = pendingHang || Hoi4Crash.hasReport(this);
        tvCrashHint.setVisibility(showHint ? View.VISIBLE : View.GONE);
        if (showHint) {
            tvCrashHint.setText(pendingHang
                    ? R.string.hoi4_logs_hang_hint : R.string.hoi4_logs_crash_hint);
        }
    }

    private void rebuildVersionRows() {
        llVersions.removeAllViews();
        if (versions.isEmpty()) return;
        String activeId = activeVersion == null ? "" : activeVersion.getId();
        for (Hoi4Version version : versions) {
            llVersions.addView(createVersionRow(version, version.getId().equals(activeId)));
            View divider = new View(this);
            divider.setBackgroundColor(getColor(R.color.hoi4_stroke));
            llVersions.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        }
    }

    private View createVersionRow(Hoi4Version version, boolean active) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        row.setClickable(true);
        row.setOnClickListener(v -> selectVersion(version));

        TextView marker = new TextView(this);
        marker.setText(active ? "●" : "○");
        marker.setTextSize(18);
        marker.setTextColor(getColor(active ? R.color.hoi4_accent : R.color.hoi4_text_dim));
        marker.setPadding(0, 0, dp(10), 0);
        row.addView(marker);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView name = new TextView(this);
        name.setText(version.getName());
        name.setTextSize(15);
        name.setTextColor(getColor(R.color.hoi4_text));
        texts.addView(name);

        TextView meta = new TextView(this);
        meta.setText(version.getDisplayMeta());
        meta.setTextSize(12);
        meta.setTextColor(getColor(R.color.hoi4_text_dim));
        texts.addView(meta);
        row.addView(texts);

        ImageButton delete = new ImageButton(this);
        delete.setImageResource(android.R.drawable.ic_menu_delete);
        delete.setBackgroundColor(Color.TRANSPARENT);
        delete.setContentDescription(getString(R.string.hoi4_delete));
        delete.setOnClickListener(v -> confirmDelete(version));
        row.addView(delete);

        return row;
    }

    private void syncRadio() {
        updatingRadio = true;
        int mode = prefs.getControlMode();
        if (mode == Hoi4Controls.JOYSTICK) rgControls.check(R.id.rbJoystick);
        else if (mode == Hoi4Controls.TWO_FINGERS) rgControls.check(R.id.rbTwoFingers);
        else if (mode == Hoi4Controls.EDGE_HOLD) rgControls.check(R.id.rbEdge);
        else rgControls.clearCheck();
        updatingRadio = false;
    }

    private void updateModeHint() {
        int mode = prefs.getControlMode();
        if (mode == Hoi4Controls.JOYSTICK) {
            tvModeHint.setText(R.string.hoi4_mode_joystick_desc);
        } else if (mode == Hoi4Controls.TWO_FINGERS) {
            tvModeHint.setText(R.string.hoi4_mode_two_desc);
        } else if (mode == Hoi4Controls.EDGE_HOLD) {
            tvModeHint.setText(R.string.hoi4_mode_edge_desc);
        } else {
            tvModeHint.setText(R.string.hoi4_mode_hint);
        }
    }

    private void selectVersion(Hoi4Version version) {
        prefs.setLastVersion(version.getId());
        if (container != null) {
            Hoi4Versions registry = new Hoi4Versions(this, container);
            registry.ensureShortcut(version, 0);
        }
        refresh();
    }

    private void confirmDelete(Hoi4Version version) {
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.hoi4_delete_confirm, version.getName()))
                .setNegativeButton(R.string.hoi4_cancel, null)
                .setPositiveButton(R.string.hoi4_delete, (dialog, which) -> {
                    if (container != null) new Hoi4Versions(this, container).delete(version);
                    if (version.getId().equals(prefs.getLastVersion())) prefs.setLastVersion("");
                    refresh();
                })
                .show();
    }

    private void updateComponents() {
        String wine = Hoi4Components.selectedWine(this);
        boolean wineReady = Hoi4Components.isWineInstalled(this, wine);
        tvWineStatus.setText(getString(R.string.hoi4_wine) + ": " + Hoi4Components.wineLabel(wine)
                + " · " + getString(wineReady ? R.string.hoi4_wine_installed : R.string.hoi4_wine_missing));
        tvWineStatus.setTextColor(getColor(wineReady ? R.color.hoi4_green : R.color.hoi4_red));
        boolean engineReady = Hoi4Installer.isEngineReady(this);
        btnWineInstall.setVisibility(!wineReady && engineReady ? View.VISIBLE : View.GONE);
        btnWineInstall.setEnabled(!busy);

        String driver = Hoi4Components.selectedDriver(this);
        String suffix = "";
        if (!Hoi4Components.isDriverInstalled(this, driver)) {
            suffix = " · " + getString(R.string.hoi4_wine_missing);
            unpackDriver(driver);
        }
        tvDriverStatus.setText(getString(R.string.hoi4_driver) + ": "
                + Hoi4Components.driverLabel(driver) + suffix);
        tvDriverStatus.setTextColor(getColor(Hoi4Components.isDriverInstalled(this, driver)
                ? R.color.hoi4_text_dim : R.color.hoi4_red));
    }

    /** Bundled drivers are unpacked on first use, never on the UI thread. */
    private void unpackDriver(String id) {
        if (id.equals(driverUnpacking)) return;
        driverUnpacking = id;
        Hoi4Components.installDriverAsync(this, id, new Hoi4Components.Result() {
            @Override
            public void onSuccess(String driverId) {
                driverUnpacking = "";
                runOnUiThread(() -> refresh());
            }

            @Override
            public void onError(String message) {
                driverUnpacking = "";
            }
        });
    }

    private void chooseWine() {
        if (busy) return;
        final String[] ids = {Hoi4Components.WINE_10_ENTRY, Hoi4Components.WINE_9};
        CharSequence[] items = new CharSequence[ids.length];
        for (int i = 0; i < ids.length; i++) {
            items[i] = Hoi4Components.wineLabel(ids[i]) + " · "
                    + getString(Hoi4Components.isWineInstalled(this, ids[i])
                    ? R.string.hoi4_wine_installed : R.string.hoi4_wine_missing);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_choose_wine)
                .setItems(items, (dialog, which) -> {
                    prefs.setWineVersion(ids[which]);
                    if (container != null) Hoi4Installer.applyComponents(this, container);
                    refresh();
                })
                .show();
    }

    private void chooseDriver() {
        if (busy) return;
        final String[] ids = Hoi4Components.DRIVERS;
        CharSequence[] items = new CharSequence[ids.length];
        for (int i = 0; i < ids.length; i++) {
            if (Hoi4Device.AUTO.equals(ids[i])) {
                items[i] = getString(R.string.hoi4_driver_auto) + " · "
                        + Hoi4Components.driverLabel(Hoi4Device.recommendedDriver(this));
            } else {
                items[i] = Hoi4Components.driverLabel(ids[i]);
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_choose_driver)
                .setItems(items, (dialog, which) -> {
                    prefs.setDriverId(ids[which]);
                    if (container != null) Hoi4Installer.applyComponents(this, container);
                    refresh();
                })
                .show();
    }

    private void installWine() {
        if (busy) return;
        if (!Hoi4Installer.isEngineReady(this)) {
            toast(R.string.hoi4_engine_required);
            return;
        }
        CharSequence[] items = {
                getString(R.string.hoi4_download),
                getString(R.string.hoi4_from_file)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_download_wine)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) startWineInstall(null);
                    else openWinePackage.launch(new String[]{"*/*"});
                })
                .show();
    }

    private void onWinePicked(Uri uri) {
        if (uri != null) startWineInstall(uri);
    }

    private void startWineInstall(Uri source) {
        if (busy) return;
        setBusy(true, getString(source == null
                ? R.string.hoi4_wine_downloading : R.string.hoi4_wine_unpacking), -1);
        Hoi4Components.installWine(this, source, (percent, message) -> runOnUiThread(() -> {
            pbStatus.setIndeterminate(percent < 0);
            if (percent >= 0) {
                pbStatus.setProgress(percent);
                tvStatus.setText(getString(R.string.hoi4_wine_downloading) + " " + percent + "%");
            } else {
                tvStatus.setText(R.string.hoi4_wine_unpacking);
            }
        }), new Hoi4Components.Result() {
            @Override
            public void onSuccess(String id) {
                runOnUiThread(() -> {
                    prefs.setWineVersion(id);
                    if (container != null) Hoi4Installer.applyComponents(Hoi4LauncherActivity.this, container);
                    setBusy(false, null, -1);
                    refresh();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    setBusy(false, null, -1);
                    showError(message);
                });
            }
        });
    }

    private void updateMods() {
        boolean ready = container != null;
        btnMods.setEnabled(!busy && ready);
        btnGameSettings.setEnabled(!busy && ready);
        if (!ready) {
            tvModsStatus.setText(R.string.hoi4_mods_need_container);
            tvSettingsStatus.setText("");
            return;
        }

        List<Hoi4Mods.Mod> mods = Hoi4Mods.list(container);
        int enabled = 0;
        for (Hoi4Mods.Mod mod : mods) if (mod.enabled) enabled++;
        tvModsStatus.setText(mods.isEmpty()
                ? getString(R.string.hoi4_mods_empty)
                : getString(R.string.hoi4_mods_count, mods.size(), enabled));

        String language = prefs.getGameLanguage();
        if (language.isEmpty()) {
            language = Hoi4GameSettings.read(container, "language", Hoi4GameSettings.LANGUAGE_EN);
        }
        String scale = prefs.getGameScale();
        if (scale.isEmpty()) {
            scale = Hoi4GameSettings.readGuiScale(container, Hoi4GameSettings.SCALE_100);
        }
        scale = Hoi4GameSettings.normalizeScale(scale);
        tvSettingsStatus.setText(getString(R.string.hoi4_settings_status,
                Hoi4GameSettings.languageLabel(language),
                Hoi4GameSettings.scaleLabel(scale)));
    }

    private void updateDlcs() {
        if (activeVersion == null) {
            tvDlcsStatus.setText(R.string.hoi4_dlc_unavailable);
            return;
        }
        List<Hoi4Dlcs.Dlc> dlcs = Hoi4Dlcs.list(activeVersion);
        if (dlcs.isEmpty()) {
            tvDlcsStatus.setText(R.string.hoi4_dlc_empty);
            return;
        }
        int enabled = Hoi4Dlcs.enabledCount(this, dlcs);
        if (enabled == dlcs.size()) {
            tvDlcsStatus.setText(getString(R.string.hoi4_dlc_all, dlcs.size()));
        } else if (enabled == 0) {
            tvDlcsStatus.setText(getString(R.string.hoi4_dlc_none, dlcs.size()));
        } else {
            tvDlcsStatus.setText(getString(R.string.hoi4_dlc_some, enabled, dlcs.size()));
        }
    }

    private void showDlcDialog() {
        if (busy || activeVersion == null) return;
        final List<Hoi4Dlcs.Dlc> dlcs = Hoi4Dlcs.list(activeVersion);
        if (dlcs.isEmpty()) {
            toast(R.string.hoi4_dlc_unavailable);
            return;
        }
        CharSequence[] names = new CharSequence[dlcs.size()];
        boolean[] checked = new boolean[dlcs.size()];
        for (int i = 0; i < dlcs.size(); i++) {
            Hoi4Dlcs.Dlc dlc = dlcs.get(i);
            names[i] = dlc.name;
            checked[i] = Hoi4Dlcs.isEnabled(this, dlc);
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_dlc)
                .setMultiChoiceItems(names, checked, (d, which, isChecked) ->
                        Hoi4Dlcs.setEnabled(this, dlcs.get(which), isChecked))
                .setPositiveButton(R.string.hoi4_ok, null)
                .setNeutralButton(R.string.hoi4_dlc_all_on,
                        (d, which) -> setAllDlcs(dlcs, true))
                .setNegativeButton(R.string.hoi4_dlc_all_off,
                        (d, which) -> setAllDlcs(dlcs, false))
                .create();
        dialog.setOnDismissListener(d -> refresh());
        dialog.show();
    }

    private void setAllDlcs(List<Hoi4Dlcs.Dlc> dlcs, boolean enabled) {
        for (Hoi4Dlcs.Dlc dlc : dlcs) Hoi4Dlcs.setEnabled(this, dlc, enabled);
        refresh();
    }

    private void toggleAdvanced() {
        advancedVisible = !advancedVisible;
        llAdvanced.setVisibility(advancedVisible ? View.VISIBLE : View.GONE);
        btnAdvanced.setText(advancedVisible
                ? R.string.hoi4_settings_hide : R.string.hoi4_settings_show);
    }

    /** The single main button: play when everything is ready, install otherwise. */
    private void onMainButton() {
        if (busy) return;
        boolean ready = activeVersion != null && container != null
                && Hoi4Installer.isEngineReady(this)
                && Hoi4Components.isWineInstalled(this, Hoi4Components.selectedWine(this));
        if (ready) {
            play();
            return;
        }
        setupAll();
    }

    /**
     * One tap: engine, Proton, container and the game are installed in order,
     * with the single progress bar of the main screen.
     */
    private void setupAll() {
        if (busy) return;
        smartInstall = true;
        if (!Hoi4Installer.isEngineReady(this)) {
            setBusy(true, getString(R.string.hoi4_engine_installing), -1);
            Hoi4Installer.ensureEngine(this, () -> runOnUiThread(() -> {
                if (!Hoi4Installer.isEngineReady(this)) {
                    failSetup(getString(R.string.hoi4_engine_required));
                    return;
                }
                setBusy(false, null, -1);
                setupWine();
            }));
            return;
        }
        setupWine();
    }

    private void setupWine() {
        String wine = Hoi4Components.selectedWine(this);
        if (Hoi4Components.isWineInstalled(this, wine)) {
            setupContainer();
            return;
        }
        setBusy(true, getString(R.string.hoi4_wine_downloading), 0);
        Hoi4Components.installWine(this, null, (percent, message) -> runOnUiThread(() -> {
            if (!busy) return;
            pbStatus.setIndeterminate(percent < 0);
            if (percent >= 0) {
                pbStatus.setProgress(percent);
                tvStatus.setText(getString(R.string.hoi4_wine_downloading) + " " + percent + "%");
            } else {
                tvStatus.setText(R.string.hoi4_wine_unpacking);
            }
        }), new Hoi4Components.Result() {
            @Override
            public void onSuccess(String id) {
                runOnUiThread(() -> {
                    prefs.setWineVersion(id);
                    container = Hoi4Installer.findContainer(Hoi4LauncherActivity.this);
                    if (container != null) {
                        Hoi4Installer.applyComponents(Hoi4LauncherActivity.this, container);
                    }
                    setBusy(false, null, -1);
                    setupContainer();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> failSetup(message));
            }
        });
    }

    private void setupContainer() {
        container = Hoi4Installer.findContainer(this);
        if (container != null) {
            startGameDownload();
            return;
        }
        setBusy(true, getString(R.string.hoi4_container_creating), -1);
        Hoi4Installer.ensureContainer(this, created -> runOnUiThread(() -> {
            container = created;
            setBusy(false, null, -1);
            if (created == null) {
                failSetup(getString(R.string.hoi4_container_required));
                return;
            }
            startGameDownload();
        }));
    }

    private void failSetup(String message) {
        smartInstall = false;
        setBusy(false, null, -1);
        refresh();
        showError(message);
    }

    /** Silent check on start, or an explicit check from the settings section. */
    private void checkUpdates(boolean force) {
        if (updateDownloading) return;
        if (force) toast(R.string.hoi4_update_checking);
        Hoi4Update.check(this, force, (update, error) -> {
            if (update == null) {
                if (error == null) {
                    pendingUpdate = null;
                    downloadedUpdate = null;
                    llUpdate.setVisibility(View.GONE);
                    File cached = new File(getCacheDir(), "hoi4-update.apk");
                    if (cached.exists()) cached.delete();
                }
                if (force) {
                    if (error != null) showError(getString(R.string.hoi4_update_error, error));
                    else toast(R.string.hoi4_update_none);
                }
                return;
            }
            pendingUpdate = update;
            downloadedUpdate = null;
            pbUpdate.setVisibility(View.GONE);
            btnUpdate.setEnabled(true);
            btnUpdate.setText(R.string.hoi4_update_install);
            tvUpdate.setText(getString(R.string.hoi4_update_available, update.versionName));
            llUpdate.setVisibility(View.VISIBLE);
            if (force) toast(getString(R.string.hoi4_update_available, update.versionName));
        });
    }

    private void installUpdate() {
        if (pendingUpdate == null || updateDownloading) return;
        if (!Hoi4Update.canInstall(this)) {
            toast(R.string.hoi4_update_allow);
            try {
                Hoi4Update.openInstallSettings(this);
            } catch (Exception e) {
                showError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            return;
        }
        if (downloadedUpdate != null && downloadedUpdate.isFile()) {
            openInstaller(downloadedUpdate);
            return;
        }
        if (pendingUpdate.size > 0
                && getCacheDir().getUsableSpace() < pendingUpdate.size + 32L * 1024 * 1024) {
            showError(getString(R.string.hoi4_update_no_space));
            return;
        }

        updateDownloading = true;
        btnUpdate.setEnabled(false);
        pbUpdate.setVisibility(View.VISIBLE);
        pbUpdate.setProgress(0);
        tvUpdate.setText(R.string.hoi4_update_downloading);
        Hoi4Update.download(this, pendingUpdate, percent -> {
            pbUpdate.setProgress(percent);
            tvUpdate.setText(getString(R.string.hoi4_update_downloading_percent, percent));
        }, new Hoi4Update.DownloadCallback() {
            @Override
            public void onSuccess(File apk) {
                updateDownloading = false;
                downloadedUpdate = apk;
                pbUpdate.setVisibility(View.GONE);
                btnUpdate.setEnabled(true);
                btnUpdate.setText(R.string.hoi4_update_install_now);
                tvUpdate.setText(R.string.hoi4_update_ready);
                openInstaller(apk);
            }

            @Override
            public void onError(String message) {
                updateDownloading = false;
                pbUpdate.setVisibility(View.GONE);
                btnUpdate.setEnabled(true);
                if (pendingUpdate != null) {
                    tvUpdate.setText(getString(R.string.hoi4_update_available,
                            pendingUpdate.versionName));
                }
                showError(getString(R.string.hoi4_update_failed, message));
            }
        });
    }

    private void openInstaller(File apk) {
        try {
            Hoi4Update.install(this, apk);
        } catch (Exception e) {
            showError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /** Collects the support bundle off the UI thread, then offers GitHub or share. */
    private void sendLogs() {
        if (reportBuilding) return;
        if (Hoi4Report.hasRelay(this)) {
            reportBuilding = true;
            btnSendLogs.setEnabled(false);
            toast(R.string.hoi4_logs_collecting);
            Hoi4Report.upload(this, pendingHang ? Hoi4Report.REASON_HANG : null,
                    (url, error) -> {
                reportBuilding = false;
                btnSendLogs.setEnabled(!busy);
                if (error != null) {
                    showError(getString(R.string.hoi4_logs_upload_failed, error));
                    return;
                }
                Hoi4Crash.clear(this);
                Hoi4Hang.clear(this);
                pendingHang = false;
                refresh();
                showSentDialog(url);
            });
            return;
        }
        reportBuilding = true;
        btnSendLogs.setEnabled(false);
        toast(R.string.hoi4_logs_collecting);
        new Thread(() -> {
            File zip = null;
            String error = null;
            try {
                zip = Hoi4Report.build(this);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            File built = zip;
            String failure = error;
            runOnUiThread(() -> {
                reportBuilding = false;
                btnSendLogs.setEnabled(!busy);
                if (built == null) {
                    showError(getString(R.string.hoi4_logs_failed, failure));
                    return;
                }
                showReportDialog(built);
            });
        }).start();
    }

    private void showSentDialog(String url) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_logs_sent_title)
                .setMessage(R.string.hoi4_logs_sent)
                .setNegativeButton(android.R.string.ok, null);
        if (url != null && !url.isEmpty()) {
            builder.setPositiveButton(R.string.hoi4_logs_open_issue,
                    (dialog, which) -> Hoi4Report.openIssue(this, url));
        }
        builder.show();
    }

    /** Shows the hang hint after an early return, or clears a successful launch. */
    private void maybeHandleHangReturn() {
        if (!Hoi4Hang.isPending(this)) return;
        long elapsed = System.currentTimeMillis() - Hoi4Hang.launchAt(this);
        if (elapsed < Hoi4Hang.MIN_ELAPSED_MS) return;
        if (Hoi4Hang.isFinished(this)) {
            Hoi4Hang.clear(this);
            pendingHang = false;
            return;
        }
        Hoi4Hang.clear(this);
        pendingHang = true;
        refresh();
    }

    /** Called three minutes after launch when the renderer marker is missing. */
    private void scheduleHangCheck() {
        if (hangCheck != null) hangHandler.removeCallbacks(hangCheck);
        hangCheck = () -> {
            hangCheck = null;
            if (!Hoi4Hang.isPending(this)) return;
            if (Hoi4Hang.isFinished(this)) {
                Hoi4Hang.clear(this);
                return;
            }
            autoReportHang();
        };
        hangHandler.postDelayed(hangCheck, Hoi4Hang.TIMEOUT_MS);
    }

    /** Sends a hang report without asking; a failure leaves the one-tap hint. */
    private void autoReportHang() {
        long at = Hoi4Hang.launchAt(this);
        if (at <= 0L || prefs.getHangReportedAt() == at) return;
        prefs.setHangReportedAt(at);
        Hoi4Hang.clear(this);
        if (!Hoi4Report.hasRelay(this)) {
            pendingHang = true;
            refresh();
            return;
        }
        Hoi4Report.upload(this, Hoi4Report.REASON_HANG, (url, error) -> {
            if (error != null) {
                pendingHang = true;
                refresh();
                return;
            }
            pendingHang = false;
            toast(R.string.hoi4_hang_sent_auto);
            refresh();
        });
    }

    private void maybeShowEula() {
        if (prefs.isEulaAccepted()) return;
        showEula(true);
    }

    /** Terms of use; the last line is deliberately small print. */
    private void showEula(boolean firstRun) {
        SpannableStringBuilder text = new SpannableStringBuilder();
        text.append(getString(R.string.hoi4_eula_body));
        text.append("\n\n");
        int fineStart = text.length();
        text.append(getString(R.string.hoi4_eula_fine));
        int fineEnd = text.length();
        text.setSpan(new RelativeSizeSpan(0.62f), fineStart, fineEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(getColor(R.color.hoi4_text_dim)),
                fineStart, fineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new StyleSpan(Typeface.ITALIC), fineStart, fineEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        TextView message = new TextView(this);
        message.setText(text);
        message.setTextSize(14);
        message.setTextColor(getColor(R.color.hoi4_text));
        message.setLineSpacing(dp(2), 1f);
        message.setPadding(dp(20), dp(8), dp(20), dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(message);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_eula_title)
                .setView(scroll)
                .setPositiveButton(R.string.hoi4_eula_accept, (dialog, which) -> {
                    prefs.setEulaAccepted(true);
                    refresh();
                });
        if (firstRun) {
            builder.setCancelable(false)
                    .setNegativeButton(R.string.hoi4_eula_decline,
                            (dialog, which) -> finish());
        } else {
            builder.setNegativeButton(android.R.string.cancel, null);
        }
        builder.show();
    }

    /** Sends a crash report silently on the next start, once per hour at most. */
    private void maybeSendCrashReport() {
        if (!Hoi4Report.hasRelay(this) || !Hoi4Crash.hasReport(this)) return;
        String text = Hoi4Crash.read(this);
        String hash = Hoi4Report.fingerprint(text);
        if (hash.equals(prefs.getReportSentHash())) return;
        if (System.currentTimeMillis() - prefs.getReportSentAt() < 60L * 60 * 1000) return;
        Hoi4Report.upload(this, (url, error) -> {
            if (error != null) return;
            prefs.setReportSentHash(hash);
            prefs.setReportSentAt(System.currentTimeMillis());
            Hoi4Crash.clear(this);
            toast(R.string.hoi4_logs_sent_auto);
            refresh();
        });
    }

    private void showReportDialog(File zip) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_logs_ready_title)
                .setMessage(R.string.hoi4_logs_ready)
                .setPositiveButton(R.string.hoi4_logs_github, (dialog, which) -> {
                    Hoi4Crash.clear(this);
                    Hoi4Hang.clear(this);
                    refresh();
                    try {
                        Hoi4Report.openIssue(this, Hoi4Report.issueUrl(this,
                                pendingHang ? Hoi4Report.REASON_HANG : null));
                    } catch (Exception e) {
                        showError(e.getMessage() == null
                                ? e.getClass().getSimpleName() : e.getMessage());
                    }
                })
                .setNeutralButton(R.string.hoi4_logs_share, (dialog, which) -> {
                    Hoi4Crash.clear(this);
                    refresh();
                    try {
                        Hoi4Report.share(this, zip);
                    } catch (Exception e) {
                        showError(e.getMessage() == null
                                ? e.getClass().getSimpleName() : e.getMessage());
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseMods() {
        if (busy || container == null) return;
        final List<Hoi4Mods.Mod> mods = Hoi4Mods.list(container);
        if (mods.isEmpty()) {
            addMod();
            return;
        }

        CharSequence[] names = new CharSequence[mods.size()];
        final boolean[] checked = new boolean[mods.size()];
        for (int i = 0; i < mods.size(); i++) {
            Hoi4Mods.Mod mod = mods.get(i);
            String meta = mod.meta();
            names[i] = meta.isEmpty() ? mod.name : mod.name + "  (" + meta + ")";
            checked[i] = mod.enabled;
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_mods_title)
                .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.hoi4_ok, (dialog, which) -> saveMods(mods, checked))
                .setNeutralButton(R.string.hoi4_mod_add, (dialog, which) -> {
                    // Keep the boxes the user just ticked before opening the chooser.
                    saveMods(mods, checked);
                    addMod();
                })
                .setNegativeButton(R.string.hoi4_cancel, null)
                .show();
    }

    private void saveMods(final List<Hoi4Mods.Mod> mods, final boolean[] checked) {
        final Container target = container;
        if (target == null) return;
        final List<String> entries = new ArrayList<>();
        for (int i = 0; i < mods.size(); i++) {
            mods.get(i).enabled = checked[i];
            if (checked[i]) entries.add(mods.get(i).entry());
        }
        prefs.setEnabledMods(entries);

        new Thread(() -> {
            try {
                Hoi4Mods.writeEnabled(target, entries);
            } catch (Exception e) {
                runOnUiThread(() -> showError(message(e)));
            }
            runOnUiThread(this::refresh);
        }).start();
    }

    private void addMod() {
        CharSequence[] items = {
                getString(R.string.hoi4_mods_download),
                getString(R.string.hoi4_mod_from_file),
                getString(R.string.hoi4_mod_from_folder)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_mod_add)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) showServerMods();
                    else if (which == 1) openModPackage.launch(new String[]{"*/*"});
                    else openModFolder.launch(null);
                })
                .show();
    }

    private void showServerMods() {
        if (busy || container == null) return;
        setBusy(true, getString(R.string.hoi4_mods_server_loading), -1);
        new Thread(() -> {
            List<Hoi4Manifest.ModEntry> mods;
            try {
                mods = fetchModsManifest();
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false, null, -1);
                    showError(getString(R.string.hoi4_mods_server_failed) + "\n" + message(e));
                });
                return;
            }
            runOnUiThread(() -> {
                setBusy(false, null, -1);
                showModsList(mods);
            });
        }, "hoi4-mods").start();
    }

    private void showModsList(List<Hoi4Manifest.ModEntry> entries) {
        if (entries.isEmpty()) {
            toast(getString(R.string.hoi4_mods_server_failed));
            return;
        }
        final List<Hoi4Mods.Mod> installed = Hoi4Mods.list(container);
        CharSequence[] items = new CharSequence[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            Hoi4Manifest.ModEntry entry = entries.get(i);
            boolean isInstalled = false;
            for (Hoi4Mods.Mod mod : installed) {
                if (mod.name.equalsIgnoreCase(entry.name)) {
                    isInstalled = true;
                    break;
                }
            }
            StringBuilder sb = new StringBuilder();
            sb.append(entry.name);
            if (!entry.version.isEmpty()) sb.append(" (").append(entry.version).append(')');
            if (!entry.description.isEmpty()) sb.append('\n').append(entry.description);
            sb.append('\n').append(Hoi4Version.formatSize(entry.size)).append(" · ")
                    .append(getString(isInstalled ? R.string.hoi4_mod_installed
                            : R.string.hoi4_mod_available));
            items[i] = sb.toString();
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_mods_server_title)
                .setItems(items, (dialog, which) -> {
                    Hoi4Manifest.ModEntry entry = entries.get(which);
                    for (Hoi4Mods.Mod mod : installed) {
                        if (mod.name.equalsIgnoreCase(entry.name)) {
                            toast(getString(R.string.hoi4_mod_installed_toast, entry.name));
                            return;
                        }
                    }
                    confirmModDownload(entry);
                })
                .setNegativeButton(R.string.hoi4_cancel, null)
                .show();
    }

    private void confirmModDownload(Hoi4Manifest.ModEntry entry) {
        String size = Hoi4Version.formatSize(entry.size);
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_mods_server_title)
                .setMessage(getString(R.string.hoi4_mod_download_confirm, entry.name, size))
                .setPositiveButton(R.string.hoi4_download, (dialog, which) -> startModDownload(entry))
                .setNegativeButton(R.string.hoi4_cancel, null)
                .show();
    }

    private void startModDownload(Hoi4Manifest.ModEntry entry) {
        if (busy || container == null) return;
        File downloads = new File(getFilesDir(), "downloads");
        long free = Math.min(Hoi4Installer.freeBytes(container.getRootDir()),
                Hoi4Installer.freeBytes(downloads));
        long required = Hoi4Download.requiredFree(entry.size, 0, entry.installedSize);
        if (free < required) {
            showError(getString(R.string.hoi4_no_space));
            return;
        }
        pendingModName = entry.name;
        Hoi4DownloadService.start(this);
        Hoi4Download.get().startMod(this, container, entry);
        showDownloadProgress(getString(R.string.hoi4_mod_downloading),
                Hoi4Download.get().getStatus());
    }

    private void onModPicked(Uri uri) {
        if (uri == null || container == null) return;
        final String name = Hoi4Installer.displayName(this, uri);
        final Container target = container;
        setBusy(true, getString(R.string.hoi4_mod_importing), -1);
        new Thread(() -> {
            try {
                enableImported(target, Hoi4Mods.importMod(this, target, uri, name,
                        (done, total, label) -> {
                        }));
                runOnUiThread(() -> {
                    setBusy(false, null, -1);
                    refresh();
                    toast(R.string.hoi4_mod_added);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false, null, -1);
                    showError(message(e));
                });
            }
        }).start();
    }

    private void onModFolderPicked(Uri treeUri) {
        if (treeUri == null || container == null) return;
        final String name = Hoi4Installer.treeDisplayName(this, treeUri);
        final Container target = container;
        setBusy(true, getString(R.string.hoi4_mod_importing), -1);
        new Thread(() -> {
            try {
                enableImported(target, Hoi4Mods.importModTree(this, target, treeUri, name,
                        (done, total, label) -> {
                        }));
                runOnUiThread(() -> {
                    setBusy(false, null, -1);
                    refresh();
                    toast(R.string.hoi4_mod_added);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false, null, -1);
                    showError(message(e));
                });
            }
        }).start();
    }

    /** Enables a freshly added mod on top of the current selection. */
    private void enableImported(Container target, Hoi4Mods.Mod added) throws Exception {
        if (added == null) return;
        List<String> enabled = prefs.isModsConfigured()
                ? prefs.getEnabledMods()
                : Hoi4Mods.readEnabled(target);
        if (!enabled.contains(added.entry())) enabled.add(added.entry());
        prefs.setEnabledMods(enabled);
        Hoi4Mods.writeEnabled(target, enabled);
    }

    private void chooseGameSettings() {
        if (busy || container == null) return;
        String language = prefs.getGameLanguage();
        if (language.isEmpty()) {
            language = Hoi4GameSettings.read(container, "language", Hoi4GameSettings.LANGUAGE_EN);
        }
        String scale = prefs.getGameScale();
        if (scale.isEmpty()) {
            scale = Hoi4GameSettings.readGuiScale(container, Hoi4GameSettings.SCALE_100);
        }
        scale = Hoi4GameSettings.normalizeScale(scale);
        String en = Hoi4GameSettings.LANGUAGE_EN.equals(language) ? " ✓" : "";
        String ru = Hoi4GameSettings.LANGUAGE_RU.equals(language) ? " ✓" : "";
        CharSequence[] items = {
                getString(R.string.hoi4_language) + ": English" + en,
                getString(R.string.hoi4_language) + ": Русский" + ru,
                getString(R.string.hoi4_ui_scale) + ": 100%" + mark(scale, Hoi4GameSettings.SCALE_100),
                getString(R.string.hoi4_ui_scale) + ": 125%" + mark(scale, Hoi4GameSettings.SCALE_125),
                getString(R.string.hoi4_ui_scale) + ": 150%" + mark(scale, Hoi4GameSettings.SCALE_150),
                getString(R.string.hoi4_ui_scale) + ": 200%" + mark(scale, Hoi4GameSettings.SCALE_200),
                getString(R.string.hoi4_reset_settings)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_game_settings)
                .setItems(items, (dialog, which) -> applyGameSetting(which))
                .show();
    }

    private static String mark(String current, String value) {
        return value.equals(current) ? " ✓" : "";
    }

    private void applyGameSetting(final int which) {
        final Container target = container;
        if (target == null) return;
        new Thread(() -> {
            try {
                switch (which) {
                    case 0:
                        prefs.setGameLanguage(Hoi4GameSettings.LANGUAGE_EN);
                        Hoi4GameSettings.setLanguage(target, Hoi4GameSettings.LANGUAGE_EN);
                        break;
                    case 1:
                        prefs.setGameLanguage(Hoi4GameSettings.LANGUAGE_RU);
                        Hoi4GameSettings.setLanguage(target, Hoi4GameSettings.LANGUAGE_RU);
                        break;
                    case 2:
                        prefs.setGameScale(Hoi4GameSettings.SCALE_100);
                        Hoi4GameSettings.setGuiScale(target, Hoi4GameSettings.SCALE_100);
                        break;
                    case 3:
                        prefs.setGameScale(Hoi4GameSettings.SCALE_125);
                        Hoi4GameSettings.setGuiScale(target, Hoi4GameSettings.SCALE_125);
                        break;
                    case 4:
                        prefs.setGameScale(Hoi4GameSettings.SCALE_150);
                        Hoi4GameSettings.setGuiScale(target, Hoi4GameSettings.SCALE_150);
                        break;
                    case 5:
                        prefs.setGameScale(Hoi4GameSettings.SCALE_200);
                        Hoi4GameSettings.setGuiScale(target, Hoi4GameSettings.SCALE_200);
                        break;
                    default:
                        prefs.setGameLanguage("");
                        prefs.setGameScale("");
                        Hoi4GameSettings.reset(target);
                        break;
                }
            } catch (Exception e) {
                runOnUiThread(() -> showError(message(e)));
            }
            runOnUiThread(this::refresh);
        }).start();
    }

    private static String message(Exception e) {
        String text = e.getMessage();
        return text == null || text.isEmpty() ? e.getClass().getSimpleName() : text;
    }

    private void chooseSource() {
        if (!Hoi4Installer.isEngineReady(this)) {
            toast(R.string.hoi4_engine_required);
            return;
        }
        CharSequence[] items = {
                getString(R.string.hoi4_install_download),
                getString(R.string.hoi4_install_archive),
                getString(R.string.hoi4_install_folder)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_choose_source)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) startGameDownload();
                    else if (which == 1) openArchive.launch(new String[]{"*/*"});
                    else openTree.launch(null);
                })
                .show();
    }

    private void startGameDownload() {
        if (busy) return;
        if (!Hoi4Installer.isEngineReady(this)) {
            toast(R.string.hoi4_engine_required);
            return;
        }
        if (!Hoi4Components.isWineInstalled(this, Hoi4Components.selectedWine(this))) {
            showError(getString(R.string.hoi4_wine_required));
            return;
        }
        if (container == null) {
            setBusy(true, getString(R.string.hoi4_container_creating), -1);
            Hoi4Installer.ensureContainer(this, created -> runOnUiThread(() -> {
                container = created;
                setBusy(false, null, -1);
                if (created == null) showError(getString(R.string.hoi4_container_required));
                else startGameDownload();
            }));
            return;
        }

        setBusy(true, getString(R.string.hoi4_download_manifest), -1);
        new Thread(() -> {
            Hoi4Manifest.Game game;
            try {
                game = fetchGameManifest();
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false, null, -1);
                    showError(getString(R.string.hoi4_download_failed, message(e)));
                });
                return;
            }
            runOnUiThread(() -> onGameManifest(game));
        }, "hoi4-manifest").start();
    }

    private static Hoi4Manifest.Game fetchGameManifest() throws IOException {
        return Hoi4Manifest.parseGame(fetchText(Hoi4Game.MANIFEST_URL, "manifest.json"));
    }

    private static List<Hoi4Manifest.ModEntry> fetchModsManifest() throws IOException {
        return Hoi4Manifest.parseMods(fetchText(Hoi4Game.MODS_URL, "mods.json"));
    }

    private static String fetchText(String url, String label) throws IOException {
        OkHttpClient client = new OkHttpClient();
        Request request = new Request.Builder().url(url).build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException(label + ": HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) throw new IOException("Empty " + label + " response");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            try (InputStream in = body.byteStream()) {
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    if (out.size() + read > Hoi4Manifest.MAX_BYTES) {
                        throw new IOException(label + " is too large");
                    }
                    out.write(buffer, 0, read);
                }
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private void onGameManifest(Hoi4Manifest.Game game) {
        setBusy(false, null, -1);
        for (Hoi4Version version : versions) {
            if (matchesVersion(version, game.version)) {
                final Hoi4Version installed = version;
                if (smartInstall) {
                    smartInstall = false;
                    prefs.setLastVersion(installed.getId());
                    refresh();
                    play();
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle(getString(R.string.hoi4_download_already, game.version))
                        .setPositiveButton(R.string.hoi4_play, (dialog, which) -> {
                            prefs.setLastVersion(installed.getId());
                            refresh();
                            play();
                        })
                        .setNegativeButton(R.string.hoi4_cancel, null)
                        .show();
                return;
            }
        }

        File downloads = new File(getFilesDir(), "downloads");
        long free = Math.min(Hoi4Installer.freeBytes(container.getRootDir()),
                Hoi4Installer.freeBytes(downloads));
        long required = Hoi4Download.requiredFree(game.archiveSize, 0, game.installedSize);
        if (free < required) {
            showError(getString(R.string.hoi4_no_space));
            return;
        }

        String archive = Hoi4Version.formatSize(game.archiveSize);
        String available = Hoi4Version.formatSize(free);
        Runnable start = () -> {
            Hoi4DownloadService.start(this);
            Hoi4Download.get().startGame(this, container, game);
            showDownloadProgress(Hoi4Download.get().getStatus());
        };
        ConnectivityManager connectivity =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean metered = connectivity != null && connectivity.isActiveNetworkMetered();
        if (smartInstall) {
            if (!metered) {
                start.run();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(R.string.hoi4_install_download)
                    .setMessage(getString(R.string.hoi4_download_metered, archive))
                    .setPositiveButton(R.string.hoi4_download, (dialog, which) -> start.run())
                    .setNegativeButton(R.string.hoi4_cancel, null)
                    .setOnDismissListener(dialog -> smartInstall = false)
                    .show();
            return;
        }
        if (metered) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.hoi4_install_download)
                    .setMessage(getString(R.string.hoi4_download_metered, archive))
                    .setPositiveButton(R.string.hoi4_download, (dialog, which) ->
                            confirmDownload(game.version, archive, available, start))
                    .setNegativeButton(R.string.hoi4_cancel, null)
                    .show();
        } else {
            confirmDownload(game.version, archive, available, start);
        }
    }

    private static boolean matchesVersion(Hoi4Version version, String gameVersion) {
        if (gameVersion == null || gameVersion.isEmpty()) return false;
        String id = version.getId();
        String name = version.getName();
        return gameVersion.equals(id) || gameVersion.equals(name)
                || (id != null && id.endsWith("-" + gameVersion))
                || (name != null && name.endsWith("-" + gameVersion));
    }

    private void confirmDownload(String version, String archive, String free, Runnable start) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_install_download)
                .setMessage(getString(R.string.hoi4_download_confirm, version, archive, free))
                .setPositiveButton(R.string.hoi4_download, (dialog, which) -> start.run())
                .setNegativeButton(R.string.hoi4_cancel, null)
                .show();
    }

    private void onDownloadStatus(Hoi4Download.Status status) {
        lastDownloadState = status.state;
        if (isDownloadActive(status.state)) {
            showDownloadProgress(downloadTitle(status), status);
            return;
        }
        dismissDownloadProgress();
        setBusy(false, null, -1);
        if (status.state == Hoi4Download.State.DONE) {
            smartInstall = false;
            if (status.mod) {
                String name = pendingModName != null ? pendingModName : status.versionId;
                pendingModName = null;
                refresh();
                toast(getString(R.string.hoi4_mod_installed_toast, name));
            } else {
                if (status.versionId != null && !status.versionId.isEmpty()) {
                    prefs.setLastVersion(status.versionId);
                }
                refresh();
                toast(R.string.hoi4_installed);
            }
        } else if (status.state == Hoi4Download.State.ERROR) {
            smartInstall = false;
            String detail = status.error != null && !status.error.isEmpty()
                    ? status.error : status.message;
            showError(getString(R.string.hoi4_download_failed, detail));
        } else if (status.state == Hoi4Download.State.CANCELLED
                || status.state == Hoi4Download.State.ALREADY_INSTALLED) {
            smartInstall = false;
            refresh();
        }
    }

    private String downloadTitle(Hoi4Download.Status status) {
        return status.mod ? getString(R.string.hoi4_mod_downloading)
                : getString(R.string.hoi4_download_notification_title);
    }

    /** Shared progress dialog for game and mod transfers; the singleton is the source of truth. */
    void showDownloadProgress(Hoi4Download.Status status) {
        showDownloadProgress(getString(R.string.hoi4_download_notification_title), status);
    }

    void showDownloadProgress(String title, Hoi4Download.Status status) {
        if (status == null || choosingCancel || isFinishing() || isDestroyed()) return;
        String message;
        switch (status.state) {
            case MANIFEST:
                message = getString(R.string.hoi4_download_manifest);
                break;
            case DOWNLOADING:
                if (status.percent >= 0) {
                    String rate = status.bytesPerSecond > 0
                            ? Hoi4Version.formatSize(status.bytesPerSecond) : "0 KB";
                    message = getString(R.string.hoi4_download_progress,
                            Math.min(100, status.percent), rate);
                } else {
                    message = status.message;
                }
                break;
            case VERIFYING:
                message = getString(R.string.hoi4_download_verifying);
                break;
            case EXTRACTING:
                message = getString(R.string.hoi4_download_extracting);
                break;
            default:
                message = status.message;
                break;
        }
        if (message == null || message.isEmpty()) {
            message = getString(R.string.hoi4_download_preparing);
        }
        if (downloadProgressDialog != null && downloadProgressDialog.isShowing()) {
            downloadProgressDialog.setTitle(title);
            downloadProgressDialog.setMessage(message);
            return;
        }
        downloadProgressDialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(false)
                .setNegativeButton(R.string.hoi4_cancel, (dialog, which) -> confirmCancelDownload())
                .show();
    }

    private void confirmCancelDownload() {
        choosingCancel = true;
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_download_cancel_title)
                .setItems(new CharSequence[]{
                        getString(R.string.hoi4_download_cancel_keep),
                        getString(R.string.hoi4_download_cancel_delete)
                }, (dialog, which) -> {
                    choosingCancel = false;
                    Hoi4Download.get().cancel(which == 1);
                    dismissDownloadProgress();
                })
                .setOnCancelListener(dialog -> {
                    choosingCancel = false;
                    Hoi4Download.Status current = Hoi4Download.get().getStatus();
                    if (isDownloadActive(current.state)) showDownloadProgress(current);
                })
                .show();
    }

    private void dismissDownloadProgress() {
        AlertDialog dialog = downloadProgressDialog;
        downloadProgressDialog = null;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }

    private static boolean isDownloadActive(Hoi4Download.State state) {
        return state == Hoi4Download.State.MANIFEST || state == Hoi4Download.State.DOWNLOADING
                || state == Hoi4Download.State.VERIFYING || state == Hoi4Download.State.EXTRACTING;
    }

    private void onArchivePicked(Uri uri) {
        if (uri == null) return;
        startInstall(uri, Hoi4Installer.displayName(this, uri), false);
    }

    private void onTreePicked(Uri uri) {
        if (uri == null) return;
        startInstall(uri, Hoi4Installer.treeDisplayName(this, uri), true);
    }

    private void startInstall(Uri uri, String displayName, boolean tree) {
        if (busy) return;
        if (!Hoi4Installer.isEngineReady(this)) {
            toast(R.string.hoi4_engine_required);
            return;
        }
        if (!Hoi4Components.isWineInstalled(this, Hoi4Components.selectedWine(this))) {
            showError(getString(R.string.hoi4_wine_required));
            return;
        }
        if (container == null) {
            setBusy(true, getString(R.string.hoi4_container_creating), -1);
            Hoi4Installer.ensureContainer(this, created -> runOnUiThread(() -> {
                container = created;
                setBusy(false, null, -1);
                if (created == null) {
                    showError(getString(R.string.hoi4_container_required));
                } else {
                    startInstall(uri, displayName, tree);
                }
            }));
            return;
        }

        setBusy(true, getString(R.string.hoi4_installing), -1);
        Hoi4Installer.installVersion(this, container, uri, displayName, tree,
                (percent, message) -> {
                    pbStatus.setIndeterminate(percent < 0);
                    if (percent >= 0) pbStatus.setProgress(percent);
                    tvStatus.setText(message == null || message.isEmpty()
                            ? getString(R.string.hoi4_installing) : message);
                },
                new Hoi4Installer.InstallCallback() {
                    @Override
                    public void onSuccess(Hoi4Version version) {
                        runOnUiThread(() -> {
                            prefs.setLastVersion(version.getId());
                            setBusy(false, null, -1);
                            refresh();
                            toast(R.string.hoi4_installed);
                        });
                    }

                    @Override
                    public void onError(String message) {
                        runOnUiThread(() -> {
                            setBusy(false, null, -1);
                            showError(message);
                        });
                    }
                });
    }

    private void installEngine() {
        if (busy) return;
        setBusy(true, getString(R.string.hoi4_engine_installing), -1);
        Hoi4Installer.ensureEngine(this, () -> runOnUiThread(() -> {
            setBusy(false, null, -1);
            if (!Hoi4Installer.isEngineReady(this)) {
                showError(getString(R.string.hoi4_engine_required));
                return;
            }
            if (Hoi4Installer.findContainer(this) == null) {
                setBusy(true, getString(R.string.hoi4_container_creating), -1);
                Hoi4Installer.ensureContainer(this, created -> runOnUiThread(() -> {
                    container = created;
                    setBusy(false, null, -1);
                    if (created == null && !Hoi4Components.isWineInstalled(
                            this, Hoi4Components.selectedWine(this))) {
                        toast(R.string.hoi4_wine_required);
                    }
                    refresh();
                }));
            } else {
                refresh();
            }
        }));
    }

    private void play() {
        if (busy || container == null || activeVersion == null) return;
        smartInstall = false;
        if (!Hoi4Components.isWineInstalled(this, Hoi4Components.selectedWine(this))) {
            showError(getString(R.string.hoi4_wine_required));
            return;
        }
        try {
            setBusy(true, getString(R.string.hoi4_launching), -1);
            pendingHang = false;
            Hoi4Hang.start(this);
            Hoi4Installer.launch(this, container, activeVersion);
            scheduleHangCheck();
        } catch (Exception e) {
            Hoi4Hang.clear(this);
            showError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            setBusy(false, null, -1);
        }
    }

    private void setBusy(boolean value, String message, int percent) {
        busy = value;
        pbStatus.setVisibility(value ? View.VISIBLE : View.GONE);
        tvStatus.setVisibility(value ? View.VISIBLE : View.GONE);
        if (value) {
            pbStatus.setIndeterminate(percent < 0);
            if (percent >= 0) pbStatus.setProgress(percent);
            tvStatus.setText(message == null ? "" : message);
        }
        btnEngine.setEnabled(!value);
        btnWine.setEnabled(!value);
        btnWineInstall.setEnabled(!value);
        btnDriver.setEnabled(!value);
        btnMods.setEnabled(!value && container != null);
        btnDlcs.setEnabled(!value && activeVersion != null);
        btnAdvanced.setEnabled(!value);
        btnCheckUpdate.setEnabled(!value);
        btnUpdate.setEnabled(!value && !updateDownloading);
        btnSendLogs.setEnabled(!value && !reportBuilding);
        btnGameSettings.setEnabled(!value && container != null);
        btnInstall.setEnabled(!value && Hoi4Installer.isEngineReady(this));
        btnPlay.setEnabled(!value);
    }

    private void showError(String message) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.hoi4_error_title)
                .setMessage(message == null ? getString(R.string.hoi4_unknown) : message)
                .setPositiveButton(R.string.hoi4_ok, null)
                .show();
    }

    private void toast(int resId) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show();
    }

    private void toast(CharSequence text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
