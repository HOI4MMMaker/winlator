package com.winlator.cmod.hoi4;

import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class Hoi4PartDownloaderTest {
    private static final Hoi4PartDownloader.Progress NO_PROGRESS =
            (done, total, bytesPerSecond, message) -> { };

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private MockWebServer server;
    private File dir;

    @Before public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        dir = temporaryFolder.newFolder("parts");
    }

    @After public void tearDown() throws Exception {
        server.shutdown();
    }

    @Test public void downloadsPartsAndVerifiesSha() throws Exception {
        byte[] first = "first-part-payload".getBytes(StandardCharsets.US_ASCII);
        byte[] second = "second-part-payload".getBytes(StandardCharsets.US_ASCII);
        Hoi4Manifest.Part p0 = part("game.part00", first);
        Hoi4Manifest.Part p1 = part("game.part01", second);
        // A complete final file must be reused without a network request.
        Files.write(new File(dir, "game.part00").toPath(), first);
        server.enqueue(new MockResponse().setBody(text(second)));

        List<File> files = download(new AtomicBoolean(false), NO_PROGRESS, p0, p1);

        assertEquals(2, files.size());
        assertEquals(new File(dir, "game.part00"), files.get(0));
        assertEquals(new File(dir, "game.part01"), files.get(1));
        assertArrayEquals(first, Files.readAllBytes(files.get(0).toPath()));
        assertArrayEquals(second, Files.readAllBytes(files.get(1).toPath()));
        assertEquals(1, server.getRequestCount());
        Set<String> names = new HashSet<>(Arrays.asList(dir.list()));
        assertEquals(new HashSet<>(Arrays.asList("game.part00", "game.part01")), names);
    }

    @Test public void resumesPartialWithRange() throws Exception {
        byte[] data = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
        Hoi4Manifest.Part part = part("game.part00", data);
        Files.write(new File(dir, "game.part00.part").toPath(), Arrays.copyOf(data, 3));
        server.enqueue(new MockResponse().setResponseCode(206)
                .setBody(text(Arrays.copyOfRange(data, 3, data.length))));

        List<File> files = download(new AtomicBoolean(false), NO_PROGRESS, part);

        assertArrayEquals(data, Files.readAllBytes(files.get(0).toPath()));
        assertEquals("bytes=3-", server.takeRequest().getHeader("Range"));
        assertFalse(new File(dir, "game.part00.part").exists());
    }

    @Test public void restartsWhenServerIgnoresRange() throws Exception {
        byte[] data = "restart-me-please".getBytes(StandardCharsets.US_ASCII);
        Hoi4Manifest.Part part = part("game.part00", data);
        Files.write(new File(dir, "game.part00.part").toPath(), "BAD".getBytes(StandardCharsets.US_ASCII));
        server.enqueue(new MockResponse().setResponseCode(200).setBody(text(data)));

        List<File> files = download(new AtomicBoolean(false), NO_PROGRESS, part);

        assertArrayEquals(data, Files.readAllBytes(files.get(0).toPath()));
        assertEquals("bytes=3-", server.takeRequest().getHeader("Range"));
        assertFalse(new File(dir, "game.part00.part").exists());
    }

    @Test public void retriesOnceOnBadHashThenFails() throws Exception {
        byte[] good = "good-content".getBytes(StandardCharsets.US_ASCII);
        byte[] bad = "evil-content".getBytes(StandardCharsets.US_ASCII);
        Hoi4Manifest.Part part = part("game.part00", good);
        server.enqueue(new MockResponse().setBody(text(bad)));
        server.enqueue(new MockResponse().setBody(text(bad)));

        try {
            download(new AtomicBoolean(false), NO_PROGRESS, part);
            fail("Expected IOException for bad hash");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("checksum"));
        }

        assertEquals(2, server.getRequestCount());
        assertFalse(new File(dir, "game.part00.part").exists());
        assertFalse(new File(dir, "game.part00").exists());
    }

    @Test public void followsRedirectAndKeepsRange() throws Exception {
        byte[] data = "redirected-payload".getBytes(StandardCharsets.US_ASCII);
        Hoi4Manifest.Part part = part("game.part00", data);
        Files.write(new File(dir, "game.part00.part").toPath(), Arrays.copyOf(data, 3));
        server.enqueue(new MockResponse().setResponseCode(302)
                .setHeader("Location", server.url("/real").toString()));
        server.enqueue(new MockResponse().setResponseCode(206)
                .setBody(text(Arrays.copyOfRange(data, 3, data.length))));

        List<File> files = download(new AtomicBoolean(false), NO_PROGRESS, part);

        assertArrayEquals(data, Files.readAllBytes(files.get(0).toPath()));
        RecordedRequest first = server.takeRequest();
        RecordedRequest second = server.takeRequest();
        assertEquals("/game.part00", first.getPath());
        assertEquals("bytes=3-", first.getHeader("Range"));
        assertEquals("/real", second.getPath());
        assertEquals("bytes=3-", second.getHeader("Range"));
    }

    @Test public void cancelStopsDownload() throws Exception {
        byte[] data = new byte[512 * 1024];
        Arrays.fill(data, (byte) 'x');
        Hoi4Manifest.Part part = part("game.part00", data);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        Hoi4PartDownloader.Progress progress = (done, total, bytesPerSecond, message) -> cancelled.set(true);
        server.enqueue(new MockResponse().setBody(text(data))
                .throttleBody(256 * 1024, 1, TimeUnit.SECONDS));

        try {
            download(cancelled, progress, part);
            fail("Expected IOException on cancellation");
        } catch (IOException expected) {
            assertTrue(expected instanceof java.io.InterruptedIOException);
        }

        assertEquals(1, server.getRequestCount());
        assertTrue(new File(dir, "game.part00.part").exists());
        assertFalse(new File(dir, "game.part00").exists());
    }

    private List<File> download(AtomicBoolean cancelled, Hoi4PartDownloader.Progress progress,
                                Hoi4Manifest.Part... parts) throws IOException {
        return new Hoi4PartDownloader(new OkHttpClient()).download(
                Arrays.asList(parts), dir, cancelled, progress);
    }

    private Hoi4Manifest.Part part(String name, byte[] data) {
        return new Hoi4Manifest.Part(name, sha256(data), server.url("/" + name).toString(), data.length);
    }

    private static String text(byte[] data) {
        return new String(data, StandardCharsets.US_ASCII);
    }

    private static String sha256(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte value : digest) builder.append(String.format("%02x", value));
            return builder.toString();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
