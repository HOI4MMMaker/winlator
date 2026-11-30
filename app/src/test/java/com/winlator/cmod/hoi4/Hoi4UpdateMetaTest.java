package com.winlator.cmod.hoi4;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class Hoi4UpdateMetaTest {
    private static final String SHA =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static String json(String versionCode, String sha, String url) {
        return "{\"versionCode\":" + versionCode
                + ",\"versionName\":\"Cmod-v13.2\",\"size\":123"
                + ",\"sha256\":\"" + sha + "\""
                + ",\"url\":\"" + url + "\"}";
    }

    @Test public void parsesValidManifest() {
        Hoi4UpdateMeta.Info info = Hoi4UpdateMeta.parse(json("21", SHA,
                "https://github.com/HOI4MMMaker/HOI5MMMakit/releases/download/v1.20.1/app-debug.apk"));
        assertNotNull(info);
        assertEquals(21, info.versionCode);
        assertEquals("Cmod-v13.2", info.versionName);
        assertEquals(123, info.size);
        assertEquals(SHA, info.sha256);
    }

    @Test public void rejectsZeroVersionCode() {
        assertNull(Hoi4UpdateMeta.parse(json("0", SHA, "https://example.com/app.apk")));
    }

    @Test public void rejectsBadChecksum() {
        assertNull(Hoi4UpdateMeta.parse(json("21", "xyz", "https://example.com/app.apk")));
    }

    @Test public void rejectsPlainHttp() {
        assertNull(Hoi4UpdateMeta.parse(json("21", SHA, "http://example.com/app.apk")));
    }

    @Test public void rejectsGarbage() {
        assertNull(Hoi4UpdateMeta.parse("not json"));
        assertNull(Hoi4UpdateMeta.parse(null));
    }
}
