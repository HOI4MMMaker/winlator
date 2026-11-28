package com.winlator.cmod.hoi4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Hoi4VersionsCleanupTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void cleanupStagingDeletesOldKeepsFreshActiveAndLooseFiles() throws Exception {
        File root = temp.newFolder("HOI4");
        File stagingRoot = new File(root, ".staging");
        assertTrue(stagingRoot.mkdirs());

        File oldStaging = new File(stagingRoot, "old-1");
        assertTrue(oldStaging.mkdirs());
        write(new File(oldStaging, "game/hoi4.exe"), "old");
        assertTrue(oldStaging.setLastModified(System.currentTimeMillis() - 2 * 3_600_000L));

        File freshStaging = new File(stagingRoot, "fresh-1");
        assertTrue(freshStaging.mkdirs());
        write(new File(freshStaging, "game/hoi4.exe"), "fresh");

        File activeOldStaging = new File(stagingRoot, "active-1");
        assertTrue(activeOldStaging.mkdirs());
        write(new File(activeOldStaging, "game/hoi4.exe"), "active");
        assertTrue(activeOldStaging.setLastModified(System.currentTimeMillis() - 2 * 3_600_000L));
        Hoi4Versions.markStagingActive(activeOldStaging);

        File looseFile = new File(stagingRoot, "leftover.tmp");
        write(looseFile, "tmp");
        assertTrue(looseFile.setLastModified(System.currentTimeMillis() - 2 * 3_600_000L));

        try {
            Hoi4Versions.cleanupStaging(root, 3_600_000L);

            assertFalse("old staging should be deleted", oldStaging.exists());
            assertTrue("fresh staging should be kept", freshStaging.exists());
            assertTrue("active old staging should be kept", activeOldStaging.exists());
            assertTrue("loose file should be untouched", looseFile.isFile());
        } finally {
            Hoi4Versions.clearStagingActive(activeOldStaging);
        }
    }

    private static void write(File file, String content) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory()) assertTrue(parent.mkdirs());
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }
}
