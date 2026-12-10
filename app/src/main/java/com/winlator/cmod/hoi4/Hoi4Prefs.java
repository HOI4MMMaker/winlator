package com.winlator.cmod.hoi4;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Small preference store for the launcher.
 *
 * <p>Kept separate from the engine preferences so that a Winlator reset does
 * not lose the selected control mode or the last played version.</p>
 */
public final class Hoi4Prefs {
    private static final String NAME = "hoi4_launcher";
    private static final String KEY_CONTROL_MODE = "control_mode";
    private static final String KEY_LAST_VERSION = "last_version";
    private static final String KEY_PROFILE_ID = "profile_id";
    private static final String KEY_PROFILE_FINGERPRINT = "profile_fingerprint";
    private static final String KEY_WINE_VERSION = "wine_version";
    private static final String KEY_DRIVER_ID = "driver_id";
    private static final String KEY_MODS = "enabled_mods";
    private static final String KEY_MODS_SET = "mods_configured";
    private static final String KEY_LANGUAGE = "game_language";
    private static final String KEY_SCALE = "game_scale";
    private static final String KEY_UPDATE_CHECKED = "update_checked_at";
    private static final String KEY_DISABLED_DLCS = "disabled_dlcs";
    private static final String KEY_REPORT_HASH = "report_sent_hash";
    private static final String KEY_REPORT_SENT_AT = "report_sent_at";
    private static final String KEY_HANG_LAUNCH_AT = "hang_launch_at";
    private static final String KEY_HANG_LOG_OFFSET = "hang_log_offset";
    private static final String KEY_HANG_REPORTED_AT = "hang_reported_at";
    private static final String KEY_EULA_ACCEPTED = "eula_accepted";
    private static final String KEY_PERF_TSO = "perf_fex_tso_fast";
    private static final String KEY_PERF_SMC = "perf_fex_smc_off";
    private static final String KEY_PERF_FRAME_SYNC = "perf_frame_sync_off";
    private static final String KEY_PERF_THREADS = "perf_dxvk_threads";
    private static final String KEY_PERF_MULTIBLOCK = "perf_fex_multiblock";
    private static final String KEY_PERF_TSO_FASTEST = "perf_fex_tso_fastest";
    private static final String KEY_PERF_AOTIR = "perf_fex_aotir_capture";
    private static final String KEY_PERF_FRAME_RATE = "perf_dxvk_frame_rate";
    private static final String KEY_PERF_ZERO_MEM_OFF = "perf_dxvk_zero_mem_off";
    private static final String KEY_PERF_BIG_CORES = "perf_cpu_big_only";
    private static final String KEY_PERF_GPLASYNC = "perf_dxvk_gplasync";
    private static final String KEY_PERF_DXVK_VERSION = "perf_dxvk_version";
    private static final String KEY_PERF_FEXCORE_VERSION = "perf_fexcore_version";
    private static final String KEY_PERF_REFRESH_RATE = "perf_game_refresh_rate";

    /** No control mode selected yet; the chooser is shown after the game appears. */
    public static final int MODE_UNSET = -1;

    private final SharedPreferences preferences;

    public Hoi4Prefs(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public int getControlMode() {
        return preferences.getInt(KEY_CONTROL_MODE, MODE_UNSET);
    }

    public void setControlMode(int mode) {
        preferences.edit().putInt(KEY_CONTROL_MODE, mode).apply();
    }

    public String getLastVersion() {
        return preferences.getString(KEY_LAST_VERSION, "");
    }

    public void setLastVersion(String id) {
        preferences.edit().putString(KEY_LAST_VERSION, id == null ? "" : id).apply();
    }

    public int getProfileId() {
        return preferences.getInt(KEY_PROFILE_ID, 0);
    }

    public void setProfileId(int id) {
        preferences.edit().putInt(KEY_PROFILE_ID, id).apply();
    }

    /** Fingerprint of the bundled profile last written to the device. */
    public String getProfileFingerprint() {
        return preferences.getString(KEY_PROFILE_FINGERPRINT, "");
    }

    public void setProfileFingerprint(String value) {
        preferences.edit().putString(KEY_PROFILE_FINGERPRINT, value == null ? "" : value).apply();
    }

    /** Entry name of the Wine build used by the container. */
    public String getWineVersion() {
        return preferences.getString(KEY_WINE_VERSION, "");
    }

    public void setWineVersion(String entry) {
        preferences.edit().putString(KEY_WINE_VERSION, entry == null ? "" : entry).apply();
    }

    /** Id of the Vulkan driver, see {@link Hoi4Components#DRIVERS}. */
    public String getDriverId() {
        return preferences.getString(KEY_DRIVER_ID, "");
    }

    public void setDriverId(String id) {
        preferences.edit().putString(KEY_DRIVER_ID, id == null ? "" : id).apply();
    }

    /** Epoch millis of the last successful launcher-update check. */
    public long getUpdateCheckedAt() {
        return preferences.getLong(KEY_UPDATE_CHECKED, 0L);
    }

    public void setUpdateCheckedAt(long value) {
        preferences.edit().putLong(KEY_UPDATE_CHECKED, value).apply();
    }

    /** Fingerprint of the crash already sent to the relay. */
    public String getReportSentHash() {
        return preferences.getString(KEY_REPORT_HASH, "");
    }

    public void setReportSentHash(String value) {
        preferences.edit().putString(KEY_REPORT_HASH, value == null ? "" : value).apply();
    }

    /** Epoch millis of the last automatic report. */
    public long getReportSentAt() {
        return preferences.getLong(KEY_REPORT_SENT_AT, 0L);
    }

    public void setReportSentAt(long value) {
        preferences.edit().putLong(KEY_REPORT_SENT_AT, value).apply();
    }

    /** True once the user accepted the terms of use. */
    public boolean isEulaAccepted() {
        return preferences.getBoolean(KEY_EULA_ACCEPTED, false);
    }

    public void setEulaAccepted(boolean value) {
        preferences.edit().putBoolean(KEY_EULA_ACCEPTED, value).apply();
    }

    /** Epoch millis of the game launch watched for a hang, 0 when idle. */
    public long getHangLaunchAt() {
        return preferences.getLong(KEY_HANG_LAUNCH_AT, 0L);
    }

    public void setHangLaunchAt(long value) {
        preferences.edit().putLong(KEY_HANG_LAUNCH_AT, value).apply();
    }

    /** Size of {@code system.log} at launch; only newer lines are inspected. */
    public long getHangLogOffset() {
        return preferences.getLong(KEY_HANG_LOG_OFFSET, 0L);
    }

    public void setHangLogOffset(long value) {
        preferences.edit().putLong(KEY_HANG_LOG_OFFSET, value).apply();
    }

    /** Launch time of the hang already reported, to avoid duplicates. */
    public long getHangReportedAt() {
        return preferences.getLong(KEY_HANG_REPORTED_AT, 0L);
    }

    public void setHangReportedAt(long value) {
        preferences.edit().putLong(KEY_HANG_REPORTED_AT, value).apply();
    }

    /** Enabled mod entries ({@code mod/name.mod}), one per line. */
    public List<String> getEnabledMods() {
        List<String> result = new ArrayList<>();
        String stored = preferences.getString(KEY_MODS, "");
        if (stored == null || stored.isEmpty()) return result;
        for (String line : stored.split("\n")) {
            if (!line.trim().isEmpty()) result.add(line.trim());
        }
        return result;
    }

    public void setEnabledMods(List<String> entries) {
        StringBuilder sb = new StringBuilder();
        for (String entry : entries) {
            if (entry == null || entry.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(entry.trim());
        }
        preferences.edit()
                .putString(KEY_MODS, sb.toString())
                .putBoolean(KEY_MODS_SET, true)
                .apply();
    }

    /** True once the user confirmed a mod selection in the launcher. */
    public boolean isModsConfigured() {
        return preferences.getBoolean(KEY_MODS_SET, false);
    }

    public String getGameLanguage() {
        return preferences.getString(KEY_LANGUAGE, "");
    }

    public void setGameLanguage(String code) {
        preferences.edit().putString(KEY_LANGUAGE, code == null ? "" : code).apply();
    }

    public String getGameScale() {
        return preferences.getString(KEY_SCALE, "");
    }

    public void setGameScale(String value) {
        preferences.edit().putString(KEY_SCALE, value == null ? "" : value).apply();
    }

    /** Ids of DLC the user switched off ({@code dlc023_man_the_guns}). */
    public Set<String> getDisabledDlcs() {
        Set<String> result = new LinkedHashSet<>();
        String stored = preferences.getString(KEY_DISABLED_DLCS, "");
        if (stored == null || stored.isEmpty()) return result;
        for (String line : stored.split("\n")) {
            if (!line.trim().isEmpty()) result.add(line.trim());
        }
        return result;
    }

    public void setDisabledDlcs(Set<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) {
            if (id == null || id.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(id.trim());
        }
        preferences.edit().putString(KEY_DISABLED_DLCS, sb.toString()).apply();
    }

    // ------------------------------------------------------- perf switches

    /** FEX TSO half-barrier off (Winlator "Fast"); small win, low risk. */
    public boolean isFexTsoFast() {
        return preferences.getBoolean(KEY_PERF_TSO, false);
    }

    public void setFexTsoFast(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_TSO, value).apply();
    }

    /** Turn FEX self-modifying-code tracking off; HOI4 does not patch code. */
    public boolean isFexSmcOff() {
        return preferences.getBoolean(KEY_PERF_SMC, false);
    }

    public void setFexSmcOff(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_SMC, value).apply();
    }

    /** Drop the present wait in the wrapper; smoother, but tearing. */
    public boolean isFrameSyncOff() {
        return preferences.getBoolean(KEY_PERF_FRAME_SYNC, false);
    }

    public void setFrameSyncOff(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_FRAME_SYNC, value).apply();
    }

    /** Shader compiler threads for DXVK; 0 keeps the DXVK default. */
    public int getDxvkCompilerThreads() {
        return preferences.getInt(KEY_PERF_THREADS, 0);
    }

    public void setDxvkCompilerThreads(int value) {
        preferences.edit().putInt(KEY_PERF_THREADS, Math.max(0, Math.min(8, value))).apply();
    }

    /** FEX multi-block JIT: fewer block exits, longer compiles; A/B only. */
    public boolean isFexMultiblock() {
        return preferences.getBoolean(KEY_PERF_MULTIBLOCK, false);
    }

    public void setFexMultiblock(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_MULTIBLOCK, value).apply();
    }

    /**
     * Full FEX TSO off (all four switches). Highest-risk lever: possible
     * races in the job system. Off unless a long stability run proves it.
     */
    public boolean isFexTsoFastest() {
        return preferences.getBoolean(KEY_PERF_TSO_FASTEST, false);
    }

    public void setFexTsoFastest(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_TSO_FASTEST, value).apply();
    }

    /**
     * Probe switch: ask FEX to capture an AOTIR cache. Probably inert in
     * the arm64ec host; the A/B script checks for cache artefacts.
     */
    public boolean isFexAotirCapture() {
        return preferences.getBoolean(KEY_PERF_AOTIR, false);
    }

    public void setFexAotirCapture(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_AOTIR, value).apply();
    }

    /**
     * DXVK frame-rate cap; 0 = uncapped. Default 60: an uncapped render
     * loop burns big cores and heats the SoC in menus/pauses, stealing
     * thermal headroom from the simulation thread. Set 0 explicitly for
     * an uncapped A/B baseline.
     */
    public int getDxvkFrameRate() {
        return preferences.getInt(KEY_PERF_FRAME_RATE, 60);
    }

    public void setDxvkFrameRate(int value) {
        preferences.edit().putInt(KEY_PERF_FRAME_RATE, Math.max(0, Math.min(240, value))).apply();
    }

    /** Skip DXVK zeroing of mapped buffers / shader scratch memory. */
    public boolean isDxvkZeroMemoryOff() {
        return preferences.getBoolean(KEY_PERF_ZERO_MEM_OFF, false);
    }

    public void setDxvkZeroMemoryOff(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_ZERO_MEM_OFF, value).apply();
    }

    /** Pin the game process to the big/fast CPU cluster only. */
    public boolean isBigCoresOnly() {
        return preferences.getBoolean(KEY_PERF_BIG_CORES, false);
    }

    public void setBigCoresOnly(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_BIG_CORES, value).apply();
    }

    /**
     * Use the gplasync DXVK build (async pipeline compile instead of
     * synchronous stalls). Older branch than stock 3.2; A/B only.
     */
    public boolean isDxvkGplAsync() {
        return preferences.getBoolean(KEY_PERF_GPLASYNC, false);
    }

    public void setDxvkGplAsync(boolean value) {
        preferences.edit().putBoolean(KEY_PERF_GPLASYNC, value).apply();
    }

    /**
     * Explicit DXVK version (asset name under {@code assets/dxwrapper});
     * empty keeps the default (3.2, or the gplasync build when toggled).
     * Sanitised to the asset-name alphabet so a stray pref cannot inject
     * separators into the version string.
     */
    public String getDxvkVersion() {
        return sanitizeVersion(preferences.getString(KEY_PERF_DXVK_VERSION, ""));
    }

    public void setDxvkVersion(String value) {
        preferences.edit().putString(KEY_PERF_DXVK_VERSION, sanitizeVersion(value)).apply();
    }

    /** Explicit FEXCore version entry; empty keeps the bundled default. */
    public String getFexCoreVersion() {
        return sanitizeVersion(preferences.getString(KEY_PERF_FEXCORE_VERSION, ""));
    }

    public void setFexCoreVersion(String value) {
        preferences.edit().putString(KEY_PERF_FEXCORE_VERSION, sanitizeVersion(value)).apply();
    }

    /** Game {@code refresh_rate} cap written to settings.txt; 0 = untouched. */
    public int getGameRefreshRate() {
        return preferences.getInt(KEY_PERF_REFRESH_RATE, 0);
    }

    public void setGameRefreshRate(int value) {
        preferences.edit().putInt(KEY_PERF_REFRESH_RATE, Math.max(0, Math.min(240, value))).apply();
    }

    private static String sanitizeVersion(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length() && sb.length() < 48; i++) {
            char c = value.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-') {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
