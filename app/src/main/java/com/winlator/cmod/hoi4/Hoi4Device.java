package com.winlator.cmod.hoi4;

import android.content.Context;
import android.os.Build;

import java.util.Locale;

/**
 * Device detection for the Vulkan driver choice.
 *
 * <p>The stock Adreno Vulkan driver is unreliable inside Winlator for the
 * Adreno 7xx/8xx families (Samsung S24/S25, Snapdragon 8 Gen 2/3/Elite):
 * DXVK either fails to create a device or renders artifacts.  Those devices
 * default to the newest bundled Turnip, which is a full Vulkan 1.4 driver for
 * the same GPU.  Every other device keeps the stock driver until the user
 * picks another one.</p>
 */
public final class Hoi4Device {
    /** Preference value meaning "pick the recommended driver for this device". */
    public static final String AUTO = "auto";

    private Hoi4Device() {
    }

    /** True for Adreno 7xx/8xx devices (Snapdragon 8 Gen 2/3/Elite/Gen 5 and 8s). */
    public static boolean isAdreno7xxOr8xx() {
        return isAdreno7xxOr8xx(fingerprint());
    }

    /** Testable core of {@link #isAdreno7xxOr8xx()}. */
    static boolean isAdreno7xxOr8xx(String raw) {
        if (raw == null) return false;
        String value = raw.toLowerCase(Locale.US);
        String[] markers = {
                "sm8650", "sm8550", "sm8475", "sm8450", "sm8750", "sm8850", "sm8635", "sm7475",
                "pineapple", "kalama", "taro", "waipio", "crow", "sun", "canoe",
                "adreno 7", "adreno 8", "adreno750", "adreno740", "adreno730", "adreno830",
                "s928", "s938", "s918"
        };
        for (String marker : markers) {
            if (value.contains(marker)) return true;
        }
        return false;
    }

    /** Driver id this device should use when the preference is "auto". */
    public static String recommendedDriver(Context context) {
        return isAdreno7xxOr8xx()
                ? "turnip26.3.0_T30"
                : Hoi4Components.DRIVER_SYSTEM;
    }

    /** Short human-readable line for the advanced panel. */
    public static String summary(Context context) {
        String soc = socModel();
        String driver = Hoi4Components.driverLabel(recommendedDriver(context));
        if (soc.isEmpty()) return driver;
        return soc + " · " + driver;
    }

    public static String socModel() {
        String model = "";
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                model = Build.SOC_MODEL;
            } catch (Exception ignored) {
            }
        }
        if (model == null || model.isEmpty() || "unknown".equalsIgnoreCase(model)) {
            model = Build.MODEL;
        }
        return model == null ? "" : model;
    }

    private static String fingerprint() {
        StringBuilder sb = new StringBuilder();
        sb.append(Build.BOARD).append(' ')
                .append(Build.HARDWARE).append(' ')
                .append(Build.DEVICE).append(' ')
                .append(Build.MODEL);
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                sb.append(' ').append(Build.SOC_MODEL).append(' ').append(Build.SOC_MANUFACTURER);
            } catch (Exception ignored) {
            }
        }
        return sb.toString().toLowerCase(Locale.US);
    }
}
