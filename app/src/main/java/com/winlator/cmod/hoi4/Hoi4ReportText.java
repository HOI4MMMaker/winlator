package com.winlator.cmod.hoi4;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Pure text helpers for the bug report: URL encoding and log truncation.
 *
 * <p>Kept free of Android imports so the rules are unit-tested on the JVM.</p>
 */
final class Hoi4ReportText {
    /** GitHub accepts long query strings, but keep the link manageable. */
    static final int MAX_BODY = 6000;
    /** How much of one game log goes into the issue body. */
    static final int MAX_TAIL = 1800;

    private Hoi4ReportText() {
    }

    /** Last {@code max} characters, keeping the newest lines of a log. */
    static String tail(String text, int max) {
        if (text == null) return "";
        String clean = text.replace("\r\n", "\n").replace('\r', '\n');
        if (max <= 0) return "";
        if (clean.length() <= max) return clean;
        return "… (начало обрезано)\n" + clean.substring(clean.length() - max);
    }

    /** {@code https://github.com/<repo>/issues/new} with encoded title and body. */
    static String issueUrl(String repo, String title, String body) {
        String capped = body == null ? "" : body;
        if (capped.length() > MAX_BODY) {
            capped = capped.substring(0, MAX_BODY) + "\n… (обрезано)";
        }
        try {
            return "https://github.com/" + repo + "/issues/new?title="
                    + encode(title) + "&body=" + encode(capped);
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    static String encode(String value) throws UnsupportedEncodingException {
        return URLEncoder.encode(value == null ? "" : value, "UTF-8").replace("+", "%20");
    }

    /**
     * Cuts text so its UTF-8 form fits {@code maxBytes}, never splitting a
     * character.  ntfy.sh rejects messages over 4 KB, and Russian text takes
     * two bytes per letter.
     */
    static String limitBytes(String text, int maxBytes) {
        if (text == null) return "";
        if (maxBytes <= 0) return "";
        String suffix = "…";
        int suffixBytes = suffix.getBytes(StandardCharsets.UTF_8).length;
        int budget = Math.max(0, maxBytes - suffixBytes);
        int bytes = 0;
        int end = 0;
        while (end < text.length()) {
            int codePoint = text.codePointAt(end);
            int length = new String(Character.toChars(codePoint))
                    .getBytes(StandardCharsets.UTF_8).length;
            if (bytes + length > budget) break;
            bytes += length;
            end += Character.charCount(codePoint);
        }
        if (end >= text.length()) return text;
        return text.substring(0, end) + suffix;
    }
}
