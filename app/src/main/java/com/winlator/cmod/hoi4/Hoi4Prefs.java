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
}
