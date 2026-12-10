package com.winlator.cmod.hoi4;

/**
 * Constants shared by the HOI4 launcher, installer and control overlay.
 *
 * <p>This class is part of our own launcher layer.  The engine (Winlator CMOD)
 * is MIT-licensed and lives in the other packages of this application.</p>
 */
public final class Hoi4Game {
    /** Published manifest of downloadable game versions. */
    public static final String MANIFEST_URL =
            "https://github.com/HOI4MMMaker/HOI5MMMakit/releases/latest/download/manifest.json";

    /** Published manifest of downloadable mods. */
    public static final String MODS_URL =
            "https://github.com/HOI4MMMaker/HOI5MMMakit/releases/latest/download/mods.json";

    /** Name of the Wine container created for the game. */
    public static final String CONTAINER_NAME = "Hearts of Iron IV";

    /** Directory inside drive_c where versions are installed. */
    public static final String GAME_DIR = "Games/HOI4";

    /** Executable we look for in an installed version. */
    public static final String EXE_NAME = "hoi4.exe";

    /** Asset directory with our data files. */
    public static final String ASSET_DIR = "hoi4";

    /** Control profile shipped with the launcher (data from the reference APK). */
    public static final String PROFILE_ASSET = ASSET_DIR + "/controls-1.icp";

    /** Control sets bundled from the reference APK (v1.2.1), installed as profiles. */
    public static final String PROFILES_ASSET_DIR = ASSET_DIR + "/profiles";

    /** Name of the profile our launcher installs from {@link #PROFILE_ASSET}. */
    public static final String PROFILE_NAME = "HOI4 RTS";

    /** Virtual screen used by the game (between HD and Full HD, stretched). */
    public static final String SCREEN_SIZE = "1600x900";

    /** Container template shipped with the launcher. */
    public static final String CONTAINER_ASSET = ASSET_DIR + "/container.json";

    /** Extra-data key that marks a container as ours. */
    public static final String EXTRA_HOI4 = "hoi4";

    /** Environment applied to the container on every launch (no debug HUD). */
    public static final String ENV_VARS = "ZINK_DESCRIPTORS=lazy ZINK_DEBUG=compact "
            + "MESA_SHADER_CACHE_DISABLE=false MESA_SHADER_CACHE_MAX_SIZE=512MB "
            + "mesa_glthread=true WINEESYNC=1 VKD3D_SHADER_MODEL=6_6 "
            + "MESA_GL_VERSION_OVERRIDE=3.3";

    /** Extra-data key understood by XServerDisplayActivity. */
    public static final String EXTRA_PROFILE = "controlsProfile";

    /**
     * Launcher env plus the optional performance switches.
     *
     * <p>FEX reads these from the environment even without a
     * {@code ~/.fex-emu/Config.json}; both are verified to be present in the
     * bundled {@code libarm64ecfex.dll}.</p>
     */
    public static String envVars(Hoi4Prefs prefs) {
        StringBuilder sb = new StringBuilder(ENV_VARS);
        if (prefs == null) return sb.toString();

        if (prefs.isFexTsoFastest()) {
            // Full TSO off: every ordering switch in the bundled FEX.
            sb.append(" FEX_TSOENABLED=0 FEX_VECTORTSOENABLED=0"
                    + " FEX_MEMCPYSETTSOENABLED=0 FEX_HALFBARRIERTSOENABLED=0");
        } else if (prefs.isFexTsoFast()) {
            // Half-barrier TSO off: Winlator's "Fast" preset.
            sb.append(" FEX_HALFBARRIERTSOENABLED=0");
        }
        if (prefs.isFexSmcOff()) {
            // HOI4 would only patch itself through an anti-tamper path it lacks.
            sb.append(" FEX_SMCCHECKS=none");
        }
        if (prefs.isFexMultiblock()) {
            sb.append(" FEX_MULTIBLOCK=1");
        }
        if (prefs.isFexAotirCapture()) {
            // Probe only: inert unless the arm64ec host accepts captures.
            sb.append(" FEX_AOTIRCAPTURE=1");
        }
        String dxvk = dxvkConfig(prefs.getDxvkCompilerThreads(),
                prefs.isDxvkZeroMemoryOff());
        if (!dxvk.isEmpty()) {
            // EnvVars splits on spaces, so the DXVK options must have none;
            // ';' separates pairs inside the single DXVK_CONFIG value.
            sb.append(" DXVK_CONFIG=").append(dxvk);
        }
        if (prefs.getDxvkFrameRate() > 0) {
            sb.append(" DXVK_FRAME_RATE=").append(prefs.getDxvkFrameRate());
        }
        return sb.toString();
    }

    /**
     * DXVK options for the perf switches, ';'-joined and space-free so the
     * value survives the container env parser. Empty when nothing is set.
     * Option names verified against the bundled DXVK 3.2 binaries.
     */
    public static String dxvkConfig(int compilerThreads, boolean zeroMemoryOff) {
        // Shorter present queue: less CPU in the present path, lower latency.
        StringBuilder sb = new StringBuilder("dxgi.maxFrameLatency=1");
        if (compilerThreads > 0) {
            sb.append(";dxvk.numCompilerThreads=").append(compilerThreads);
        }
        if (zeroMemoryOff) {
            if (sb.length() > 0) sb.append(';');
            sb.append("dxvk.zeroMappedMemory=False;dxvk.zeroShaderScratchMemory=False");
        }
        return sb.toString();
    }

    /**
     * CPU list of the fastest cluster from per-core capacities (as reported
     * in {@code cpu_capacity}), e.g. {@code "4,5,6,7"} on a 4+4 SoC.
     * Returns an empty string when all cores report equal capacity, so the
     * caller keeps the default all-cores list.
     */
    public static String bigCoreList(int[] capacities) {
        if (capacities == null || capacities.length == 0) return "";
        int max = Integer.MIN_VALUE;
        int min = Integer.MAX_VALUE;
        for (int capacity : capacities) {
            max = Math.max(max, capacity);
            min = Math.min(min, capacity);
        }
        if (max == min) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < capacities.length; i++) {
            if (capacities[i] == max) {
                if (sb.length() > 0) sb.append(',');
                sb.append(i);
            }
        }
        return sb.toString();
    }

    /** Wine build used when nothing else is selected, see {@link Hoi4Components}. */
    public static final String WINE_VERSION = Hoi4Components.WINE_10_ENTRY;

    private Hoi4Game() {
    }
}
