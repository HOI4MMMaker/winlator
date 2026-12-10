package com.winlator.cmod.hoi4;

/**
 * Pure driver-selection logic, free of Android imports so it can be unit tested.
 *
 * <p>The engine picks the Vulkan ICD from the container's
 * {@code graphicsDriverConfig}:</p>
 * <ul>
 *   <li>{@code adrenotoolsTurnip=1} + a Turnip version: the adrenotools
 *       <em>wrapper</em> ICD with Turnip's {@code vulkan.purple.so} behind it.</li>
 *   <li>{@code adrenotoolsTurnip=0} + a Turnip version: Mesa's
 *       {@code freedreno_icd.aarch64.json}, i.e. no wrapper at all.</li>
 *   <li>{@code version=System}: the stock Adreno driver through the wrapper.</li>
 * </ul>
 */
public final class Hoi4DriverConfig {
    /** Suffix marking the Mesa freedreno ICD instead of the adrenotools wrapper. */
    public static final String FREEDRENO_SUFFIX = "_fd";

    public static final String SYSTEM = "System";

    private Hoi4DriverConfig() {
    }

    /** Driver id without the freedreno marker. */
    public static String baseDriver(String id) {
        if (id == null) return SYSTEM;
        return id.endsWith(FREEDRENO_SUFFIX)
                ? id.substring(0, id.length() - FREEDRENO_SUFFIX.length())
                : id;
    }

    public static boolean isFreedreno(String id) {
        return id != null && id.endsWith(FREEDRENO_SUFFIX);
    }

    /** Value for {@code Container.setGraphicsDriverConfig}. */
    public static String config(String id) {
        return config(id, false);
    }

    public static String config(String id, boolean frameSyncNever) {
        String base = baseDriver(id);
        String turnip = SYSTEM.equals(base) || isFreedreno(id) ? "0" : "1";
        return "version=" + base + ";blacklistedExtensions=" + ";maxDeviceMemory=0"
                + ";adrenotoolsTurnip=" + turnip
                + ";frameSync=" + (frameSyncNever ? "Never" : "Normal");
    }
}
