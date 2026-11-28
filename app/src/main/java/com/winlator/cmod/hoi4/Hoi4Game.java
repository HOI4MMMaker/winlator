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

    /** Shortcut extra-data key understood by XServerDisplayActivity. */
    public static final String EXTRA_PROFILE = "controlsProfile";

    /** Wine build used when nothing else is selected, see {@link Hoi4Components}. */
    public static final String WINE_VERSION = Hoi4Components.WINE_10_ENTRY;

    private Hoi4Game() {
    }
}
