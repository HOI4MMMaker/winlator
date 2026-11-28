package com.winlator.cmod.hoi4;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

public class Hoi4DownloadTest {
    @Test public void requiredFreeCountsRemainingAndInstalled() {
        assertEquals(500 + 500 + Hoi4Download.MARGIN_BYTES,
                Hoi4Download.requiredFree(600, 100, 500));
    }

    @Test public void requiredFreeNeverNegative() {
        assertEquals(500 + Hoi4Download.MARGIN_BYTES,
                Hoi4Download.requiredFree(600, 900, 500));
    }

    @Test public void safeNameRejectsDotPaths() {
        for (String value : new String[] {".", "..", "...", "", "  "}) {
            try {
                Hoi4Download.safeName(value);
                fail("Expected rejection of " + value);
            } catch (IllegalArgumentException expected) {
                // Unsafe version/mod ids must never become a download directory.
            }
        }
    }

    @Test public void safeNameKeepsNormalVersion() {
        assertEquals("1.10.2-hotfix", Hoi4Download.safeName("1.10.2-hotfix"));
    }

    @Test public void downloadDirRejectsParentTraversal() throws IOException {
        File base = Files.createTempDirectory("hoi4-download-").toFile();
        try {
            try {
                Hoi4Download.downloadDir(base, "..");
                fail("Parent directory must not be accepted");
            } catch (IOException expected) {
                // Canonical path escapes downloads/.
            }
            try {
                Hoi4Download.downloadDir(base, ".");
                fail("Base directory must not be accepted");
            } catch (IOException expected) {
                // Canonical path equals downloads/.
            }
        } finally {
            base.delete();
        }
    }

    @Test public void downloadDirAcceptsNormalName() throws IOException {
        File base = Files.createTempDirectory("hoi4-download-").toFile();
        try {
            assertEquals(new File(base, "1.10.2"),
                    Hoi4Download.downloadDir(base, "1.10.2"));
        } finally {
            base.delete();
        }
    }

    @Test public void cancelPublishesCancelledAndAllowsRestart() {
        List<Hoi4Download.Status> seen = new ArrayList<>();
        Hoi4Download download = new Hoi4Download(runnable -> runnable.run());
        download.addListener(seen::add);

        assertNotNull(download.begin(false, "1.10"));
        download.cancel(false);

        assertEquals(Hoi4Download.State.CANCELLED, download.getStatus().state);
        assertEquals(Hoi4Download.State.CANCELLED, seen.get(seen.size() - 1).state);
        assertNotNull(download.begin(false, "1.11"));
        assertEquals(Hoi4Download.State.DOWNLOADING, download.getStatus().state);
    }
}
