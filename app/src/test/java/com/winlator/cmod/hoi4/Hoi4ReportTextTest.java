package com.winlator.cmod.hoi4;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Hoi4ReportTextTest {
    @Test public void tailKeepsTheNewestLines() {
        String text = "old\nmiddle\nnew";
        assertEquals("… (начало обрезано)\nnew", Hoi4ReportText.tail(text, 3));
        assertEquals(text, Hoi4ReportText.tail(text, 100));
        assertEquals("", Hoi4ReportText.tail(null, 10));
        assertEquals("", Hoi4ReportText.tail(text, 0));
    }

    @Test public void issueUrlEncodesTitleAndBody() throws Exception {
        String url = Hoi4ReportText.issueUrl("o/r", "a b", "line1\nline2");
        assertTrue(url.startsWith("https://github.com/o/r/issues/new?title=a%20b&body="));
        assertFalse(url.contains(" "));
        assertTrue(url.contains("line1%0Aline2"));
    }

    @Test public void issueUrlCapsLongBodies() {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 7000; i++) body.append('x');
        String url = Hoi4ReportText.issueUrl("o/r", "t", body.toString());
        assertTrue(url.length() < 7000);
        assertTrue(url.contains("%E2%80%A6"));
    }

    @Test public void limitBytesKeepsUtf8Whole() {
        String cut = Hoi4ReportText.limitBytes("привет", 7);
        assertEquals("пр…", cut);
        assertTrue(cut.getBytes(StandardCharsets.UTF_8).length <= 7);
        assertEquals("abc", Hoi4ReportText.limitBytes("abc", 10));
        assertEquals("", Hoi4ReportText.limitBytes(null, 10));
        assertEquals("", Hoi4ReportText.limitBytes("abc", 0));
    }
}
