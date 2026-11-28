package com.winlator.cmod.hoi4;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class Hoi4ArchiveTarTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void extractsFilesAndCountsBytes() throws Exception {
        byte[] tar = buildTar(
                entry("hoi4.exe", "exe-data"),
                entry("data/a.txt", "hello")
        );

        File destination = temp.newFolder("out");
        long written;
        try (TarArchiveInputStream in = new TarArchiveInputStream(new ByteArrayInputStream(tar))) {
            written = Hoi4Archive.extractTar(in, destination, null, "test");
        }

        assertTrue(written > 0);
        assertEquals("exe-data", read(destination, "hoi4.exe"));
        assertEquals("hello", read(destination, "data/a.txt"));
    }

    @Test(expected = IOException.class)
    public void rejectsTraversalEntry() throws Exception {
        byte[] tar = buildTar(entry("../evil", "boom"));
        File destination = temp.newFolder("out-traversal");
        try (TarArchiveInputStream in = new TarArchiveInputStream(new ByteArrayInputStream(tar))) {
            Hoi4Archive.extractTar(in, destination, null, "test");
        }
    }

    private static byte[] buildTar(TarEntry... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(bytes)) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (TarEntry entry : entries) {
                TarArchiveEntry tarEntry = new TarArchiveEntry(entry.name);
                tarEntry.setSize(entry.data.length);
                tar.putArchiveEntry(tarEntry);
                tar.write(entry.data);
                tar.closeArchiveEntry();
            }
            tar.finish();
        }
        return bytes.toByteArray();
    }

    private static TarEntry entry(String name, String content) {
        return new TarEntry(name, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File root, String relative) throws IOException {
        return new String(Files.readAllBytes(new File(root, relative).toPath()), StandardCharsets.UTF_8);
    }

    private static final class TarEntry {
        final String name;
        final byte[] data;

        TarEntry(String name, byte[] data) {
            this.name = name;
            this.data = data;
        }
    }
}
