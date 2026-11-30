package com.winlator.cmod.hoi4;

import org.json.JSONObject;

/**
 * Parsed {@code apk.json} published next to the release APK.
 *
 * <p>Pure Java on purpose: the launcher parses the manifest on a background
 * thread, and the format is unit-tested without an Android runtime.</p>
 */
final class Hoi4UpdateMeta {
    /** One published launcher build. */
    static final class Info {
        final int versionCode;
        final String versionName;
        final long size;
        final String sha256;
        final String url;

        Info(int versionCode, String versionName, long size, String sha256, String url) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.size = size;
            this.sha256 = sha256;
            this.url = url;
        }
    }

    private Hoi4UpdateMeta() {
    }

    /** Returns {@code null} when the document is missing required fields. */
    static Info parse(String json) {
        if (json == null) return null;
        try {
            JSONObject object = new JSONObject(json);
            int versionCode = object.optInt("versionCode", 0);
            String versionName = object.optString("versionName", "").trim();
            long size = object.optLong("size", 0);
            String sha256 = object.optString("sha256", "").trim().toLowerCase();
            String url = object.optString("url", "").trim();
            if (versionCode <= 0 || versionName.isEmpty()) return null;
            if (!sha256.matches("[0-9a-f]{64}")) return null;
            if (!url.startsWith("https://")) return null;
            if (size < 0) return null;
            return new Info(versionCode, versionName, size, sha256, url);
        } catch (Exception e) {
            return null;
        }
    }
}
