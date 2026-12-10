package com.winlator.cmod.hoi4;

/**
 * Pure DXVK version/flag selection, kept free of Android imports (and of
 * {@link Hoi4Installer}'s static initialiser) so it can be unit tested.
 */
public final class Hoi4DxvkConfig {
    public static final String STOCK_VERSION = "3.2";
    public static final String GPLASYNC_VERSION = "2.4.1-1-gplasync-arm64ec";

    private Hoi4DxvkConfig() {
    }

    /**
     * DXWrapper config for the perf prefs. An explicit version pref wins;
     * otherwise the gplasync toggle picks the arm64ec gplasync build with
     * async compile on, and stock 3.2 keeps both flags off (its binaries
     * ignore them).
     */
    public static String config(String versionPref, boolean gplAsyncToggle) {
        String version = versionPref;
        boolean gplAsync;
        if (version == null || version.isEmpty()) {
            gplAsync = gplAsyncToggle;
            version = gplAsync ? GPLASYNC_VERSION : STOCK_VERSION;
        } else {
            gplAsync = version.contains("gplasync");
        }
        String async = gplAsync ? "1" : "0";
        return "version=" + version + ",framerate=0,async=" + async + ",asyncCache=" + async
                + ",vkd3dVersion=None,vkd3dLevel=12_1,ddrawrapper=none,csmt=3,"
                + "videoMemorySize=2048,strict_shader_math=1,OffscreenRenderingMode=fbo,renderer=gl";
    }
}
