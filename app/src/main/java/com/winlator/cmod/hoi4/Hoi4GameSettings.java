package com.winlator.cmod.hoi4;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.FileUtils;

import java.io.File;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small editor for the game's {@code settings.txt}.
 *
 * <p>The file mixes top-level keys ({@code language}) with a {@code graphics}
 * block ({@code gui_scale}, {@code fullScreen}).  Only those keys are touched,
 * so volumes, keybinds and everything else the game wrote stay intact.</p>
 *
 * <p>The game creates the file on its first run; before that the launcher only
 * remembers the choice and writes it on the next start.</p>
 */
public final class Hoi4GameSettings {
    private static final String TAG = "Hoi4GameSettings";
    private static final String FILE_NAME = "settings.txt";

    public static final String LANGUAGE_EN = "l_english";
    public static final String LANGUAGE_RU = "l_russian";

    public static final String SCALE_100 = "1.000000";
    public static final String SCALE_125 = "1.250000";
    public static final String SCALE_150 = "1.500000";
    public static final String SCALE_200 = "2.000000";

    private static final Pattern GRAPHICS_OPEN =
            Pattern.compile("(?m)^[ \\t]*graphics[ \\t]*=[ \\t]*\\{");
    private static final Pattern GUI_SCALE =
            Pattern.compile("(?m)^[ \\t]*gui_scale[ \\t]*=[ \\t]*\"?([^\"\\r\\n]*)\"?[ \\t]*$");
    private static final Pattern FULLSCREEN =
            Pattern.compile("(?m)^[ \\t]*fullScreen[ \\t]*=[ \\t]*\"?([^\"\\r\\n]*)\"?[ \\t]*$");
    private static final Pattern SIZE =
            Pattern.compile("(?m)^[ \\t]*size[ \\t]*=[ \\t]*\\{[^}]*\\}[ \\t]*$");
    private static final Pattern MIN_GUI =
            Pattern.compile("(?m)^[ \\t]*min_gui[ \\t]*=[ \\t]*\\{[^}]*\\}[ \\t]*$");
    private static final Pattern REFRESH_RATE =
            Pattern.compile("(?m)^[ \\t]*refresh_rate[ \\t]*=[ \\t]*\"?([^\"\\r\\n]*)\"?[ \\t]*$");

    /**
     * Logical space the game reserves for windows.  The game caps
     * {@code gui_scale} at {@code size / min_gui}, so a smaller value is what
     * lets the interface grow past the resolution-derived default.
     */
    public static final String MIN_GUI_VALUE = "800x450";

    /** Default UI scale at {@link Hoi4Game#SCREEN_SIZE} (native is 1.0). */
    public static final String SCALE_DEFAULT = "1.500000";

    private Hoi4GameSettings() {
    }

    public static File settingsFile(Container container) {
        return new File(Hoi4Mods.userDir(container), FILE_NAME);
    }

    public static String languageLabel(String code) {
        if (LANGUAGE_RU.equals(code)) return "Русский";
        return "English";
    }

    public static String scaleLabel(String value) {
        String scale = normalizeScale(value);
        if (SCALE_200.equals(scale)) return "200%";
        if (SCALE_150.equals(scale)) return "150%";
        if (SCALE_125.equals(scale)) return "125%";
        return "100%";
    }

    /** Maps {@code 1.5}, {@code 1.500000} and friends to the canonical value. */
    public static String normalizeScale(String value) {
        if (value == null) return SCALE_100;
        try {
            float scale = Float.parseFloat(value.trim());
            String[] canonical = {SCALE_100, SCALE_125, SCALE_150, SCALE_200};
            float[] values = {1.0f, 1.25f, 1.5f, 2.0f};
            int best = 0;
            float bestDiff = Float.MAX_VALUE;
            for (int i = 0; i < values.length; i++) {
                float diff = Math.abs(scale - values[i]);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = i;
                }
            }
            return canonical[best];
        } catch (NumberFormatException ignored) {
        }
        return SCALE_100;
    }

    /** Current value of a top-level key, or {@code fallback}. */
    public static String read(Container container, String key, String fallback) {
        String text = readFile(container);
        if (text == null) return fallback;
        Matcher matcher = topLevel(key).matcher(text);
        if (!matcher.find()) return fallback;
        return valueOr(matcher.group(1), fallback);
    }

    public static String readGuiScale(Container container, String fallback) {
        String text = readFile(container);
        if (text == null) return fallback;
        int[] block = graphicsBlock(text);
        if (block != null) {
            Matcher matcher = GUI_SCALE.matcher(text);
            matcher.region(block[0], block[1]);
            if (matcher.find()) return valueOr(matcher.group(1), fallback);
        }
        // Older builds kept it at the top level.
        Matcher top = topLevel("gui_scale").matcher(text);
        return top.find() ? valueOr(top.group(1), fallback) : fallback;
    }

    public static void setLanguage(Container container, String code) throws IOException {
        writeTopLevel(container, "language", code, true);
    }

    public static void setGuiScale(Container container, String value) throws IOException {
        writeInGraphics(container, GUI_SCALE, "gui_scale", value);
    }

    /** Keeps the game window in sync with the container's virtual screen. */
    public static void setSize(Container container, String screenSize) throws IOException {
        if (screenSize == null) return;
        String[] parts = screenSize.split("x");
        if (parts.length != 2) return;
        writeInGraphics(container, SIZE, "size", "{ x=" + parts[0] + " y=" + parts[1] + " }");
    }

    /**
     * Lowers the logical minimum so that the game accepts our {@code gui_scale}
     * instead of clamping it back to {@code screen height / 800}.
     */
    public static void setMinGui(Container container, String value) throws IOException {
        String[] parts = value.split("x");
        if (parts.length != 2) return;
        writeInGraphics(container, MIN_GUI, "min_gui", "{ x=" + parts[0] + " y=" + parts[1] + " }");
    }

    public static void setFullscreen(Container container, boolean fullscreen) throws IOException {
        writeInGraphics(container, FULLSCREEN, "fullScreen", fullscreen ? "yes" : "no");
    }

    /**
     * Caps the game's own frame rate via {@code refresh_rate} in the
     * graphics block. {@code hz <= 0} leaves the file untouched. The key is
     * standard Clausewitz; if a build ignores it, nothing breaks.
     */
    public static void setRefreshRate(Container container, int hz) throws IOException {
        if (hz <= 0) return;
        writeInGraphics(container, REFRESH_RATE, "refresh_rate", Integer.toString(hz));
    }

    public static String readRefreshRate(Container container, String fallback) {
        String text = readFile(container);
        if (text == null) return fallback;
        int[] block = graphicsBlock(text);
        if (block != null) {
            Matcher matcher = REFRESH_RATE.matcher(text);
            matcher.region(block[0], block[1]);
            if (matcher.find()) return valueOr(matcher.group(1), fallback);
        }
        return fallback;
    }

    public static void reset(Container container) {
        File file = settingsFile(container);
        if (file.exists()) FileUtils.delete(file);
    }

    /**
     * Re-applies the launcher's choices before a game start; the game itself
     * rewrites the file on exit, so this runs on every launch.
     */
    public static void applySaved(Context context, Container container) {
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        try {
            // The game creates settings.txt on its first run, and without one
            // it starts in English at the native UI scale.  Write a minimal
            // file up front so the very first launch already uses our
            // language and scale.
            if (!settingsFile(container).isFile()) createDefaults(container, prefs);

            String language = prefs.getGameLanguage();
            if (language != null && !language.isEmpty()) setLanguage(container, language);

            // The game rewrites these on exit: the window size follows our
            // virtual screen, min_gui stays low enough to allow a larger UI.
            setSize(container, container.getScreenSize());
            setMinGui(container, MIN_GUI_VALUE);

            String scale = prefs.getGameScale();
            setGuiScale(container, normalizeScale(scale == null || scale.isEmpty()
                    ? SCALE_DEFAULT : scale));
        } catch (IOException e) {
            Log.w(TAG, "Cannot apply game settings", e);
        }
    }

    private static void createDefaults(Container container, Hoi4Prefs prefs) throws IOException {
        String language = prefs.getGameLanguage();
        if (language == null || language.isEmpty()) language = LANGUAGE_RU;
        String prefsScale = prefs.getGameScale();
        String scale = (prefsScale == null || prefsScale.isEmpty())
                ? SCALE_DEFAULT : normalizeScale(prefsScale);
        String screen = container.getScreenSize();
        String[] size = screen == null ? new String[0] : screen.split("x");
        String[] minGui = MIN_GUI_VALUE.split("x");
        if (size.length != 2 || minGui.length != 2) return;

        StringBuilder text = new StringBuilder();
        text.append("language=\"").append(language).append("\"\n");
        text.append("graphics={\n");
        text.append("\tsize={ x=").append(size[0]).append(" y=").append(size[1]).append(" }\n");
        text.append("\tmin_gui={ x=").append(minGui[0]).append(" y=").append(minGui[1]).append(" }\n");
        text.append("\tgui_scale=").append(scale).append("\n");
        text.append("\tfullScreen=no\n");
        text.append("\tborderless=yes\n");
        text.append("}\n");

        File file = settingsFile(container);
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        if (!FileUtils.writeString(file, text.toString())) {
            throw new IOException("Cannot write " + file);
        }
    }

    private static String readFile(Container container) {
        File file = settingsFile(container);
        if (!file.isFile()) return null;
        String text = FileUtils.readString(file);
        if (text == null) return null;
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        return text;
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static void writeTopLevel(Container container, String key, String value, boolean quoted)
            throws IOException {
        String text = readFile(container);
        if (text == null) return;

        String replacement = key + "=" + (quoted ? "\"" + value + "\"" : value);
        Matcher matcher = topLevel(key).matcher(text);
        if (matcher.find()) {
            text = matcher.replaceFirst(Matcher.quoteReplacement(replacement));
        } else {
            String nl = text.contains("\r\n") ? "\r\n" : "\n";
            String separator = text.isEmpty() || text.endsWith("\n") ? "" : nl;
            text = text + separator + replacement + nl;
        }
        if (!FileUtils.writeString(settingsFile(container), text)) {
            throw new IOException("Cannot write " + FILE_NAME);
        }
    }

    /** Replaces {@code key} inside the {@code graphics { ... }} block. */
    private static void writeInGraphics(Container container, Pattern pattern, String key,
                                        String value) throws IOException {
        String text = readFile(container);
        if (text == null) return;

        int[] block = graphicsBlock(text);
        if (block == null) {
            // No graphics block yet: leave the file alone, the game will add it.
            return;
        }

        Matcher matcher = pattern.matcher(text);
        matcher.region(block[0], block[1]);
        if (matcher.find()) {
            int lineStart = matcher.start();
            int keyStart = lineStart;
            while (keyStart < matcher.end()
                    && (text.charAt(keyStart) == ' ' || text.charAt(keyStart) == '\t')) {
                keyStart++;
            }
            String indent = text.substring(lineStart, keyStart);
            text = text.substring(0, lineStart)
                    + indent + key + "=" + value
                    + text.substring(matcher.end());
        } else {
            String nl = text.contains("\r\n") ? "\r\n" : "\n";
            text = text.substring(0, block[0])
                    + nl + "\t" + key + "=" + value
                    + text.substring(block[0]);
        }
        if (!FileUtils.writeString(settingsFile(container), text)) {
            throw new IOException("Cannot write " + FILE_NAME);
        }
    }

    /**
     * Range of the {@code graphics { ... }} contents: {@code [start, end)}.
     * Returns {@code null} when the block is absent or unbalanced.
     */
    private static int[] graphicsBlock(String text) {
        Matcher matcher = GRAPHICS_OPEN.matcher(text);
        if (!matcher.find()) return null;
        int open = text.indexOf('{', matcher.start());
        if (open < 0) return null;

        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return new int[]{open + 1, i};
            }
        }
        return null;
    }

    /** Matches only top-level lines (the game indents keys inside blocks). */
    private static Pattern topLevel(String key) {
        return Pattern.compile("(?m)^" + Pattern.quote(key)
                + "[ \\t]*=[ \\t]*\"?([^\"\\r\\n]*)\"?[ \\t]*$");
    }
}
