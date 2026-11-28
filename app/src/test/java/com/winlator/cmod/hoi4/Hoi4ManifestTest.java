package com.winlator.cmod.hoi4;

import org.junit.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class Hoi4ManifestTest {
    private static final String SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test public void parsesValidGame() throws Exception {
        Hoi4Manifest.Game game = Hoi4Manifest.parseGame(gameJson("v1.20.1", SHA));
        assertEquals("1.20.1", game.version);
        assertEquals(10, game.archiveSize);
        assertEquals(2, game.parts.size());
    }

    @Test(expected = IOException.class) public void rejectsPartSumMismatch() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", SHA).replace("\"archiveSize\":10", "\"archiveSize\":11"));
    }

    @Test(expected = IOException.class) public void rejectsBadSha() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", "xyz"));
    }

    @Test(expected = IOException.class) public void rejectsHttpUrl() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", SHA).replace("https://", "http://"));
    }

    @Test(expected = IOException.class) public void rejectsTraversalName() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", SHA).replace("game.tar.zst.part00", "../evil"));
    }

    @Test public void parsesModsWithFile() throws Exception {
        List<Hoi4Manifest.ModEntry> mods = Hoi4Manifest.parseMods(modsJson());
        assertEquals(1, mods.size());
        assertEquals("equestria.zip", mods.get(0).file);
        assertEquals(5, mods.get(0).size);
        assertEquals("Full conversion mod", mods.get(0).description);
    }

    @Test public void modDescriptionIsOptional() throws Exception {
        List<Hoi4Manifest.ModEntry> mods = Hoi4Manifest.parseMods(
                modsJson().replace("\"description\":\"Full conversion mod\",", ""));
        assertEquals("", mods.get(0).description);
    }

    @Test(expected = IOException.class) public void rejectsModWithoutFile() throws Exception {
        Hoi4Manifest.parseMods(modsJson().replace("\"file\":\"equestria.zip\",", ""));
    }

    @Test(expected = IOException.class) public void rejectsOversizedGamePart() throws Exception {
        Hoi4Manifest.parseGame(gameWithPartSize(3221225473L));
    }

    @Test(expected = IOException.class) public void rejectsOversizedSingleModFile() throws Exception {
        Hoi4Manifest.parseMods(modsJson().replace("\"size\":5,", "\"size\":3221225473,"));
    }

    @Test(expected = IOException.class) public void rejectsOversizedModPart() throws Exception {
        Hoi4Manifest.parseMods(modsWithPartsJson(3221225473L));
    }

    private static String gameJson(String version, String sha) {
        return "{\"schema\":1,\"game\":\"hoi4\",\"version\":\"" + version + "\","
                + "\"format\":\"tar.zst\",\"archiveSize\":10,\"installedSize\":20,"
                + "\"parts\":["
                + "{\"name\":\"game.tar.zst.part00\",\"size\":5,\"sha256\":\"" + sha
                + "\",\"url\":\"https://example.com/game.tar.zst.part00\"},"
                + "{\"name\":\"game.tar.zst.part01\",\"size\":5,\"sha256\":\"" + sha
                + "\",\"url\":\"https://example.com/game.tar.zst.part01\"}"
                + "]}";
    }

    private static String gameWithPartSize(long partSize) {
        return "{\"schema\":1,\"game\":\"hoi4\",\"version\":\"v1\","
                + "\"format\":\"tar.zst\",\"archiveSize\":" + partSize + ",\"installedSize\":20,"
                + "\"parts\":[{\"name\":\"game.tar.zst.part00\",\"size\":" + partSize
                + ",\"sha256\":\"" + SHA + "\",\"url\":\"https://example.com/game.tar.zst.part00\"}]}";
    }

    private static String modsJson() {
        return "{\"schema\":1,\"game\":\"hoi4\",\"gameVersion\":\"1.20.1\",\"mods\":[{"
                + "\"id\":\"equestria\",\"name\":\"Equestria at War\",\"version\":\"2.6.4.2\","
                + "\"supported\":\"1.20.*\",\"description\":\"Full conversion mod\","
                + "\"file\":\"equestria.zip\",\"size\":5,"
                + "\"installedSize\":20,\"sha256\":\"" + SHA + "\","
                + "\"url\":\"https://example.com/equestria.zip\"}]}";
    }

    private static String modsWithPartsJson(long partSize) {
        return "{\"schema\":1,\"game\":\"hoi4\",\"gameVersion\":\"1.20.1\",\"mods\":[{"
                + "\"id\":\"equestria\",\"name\":\"Equestria at War\",\"version\":\"2.6.4.2\","
                + "\"supported\":\"1.20.*\",\"file\":\"equestria.zip\",\"size\":" + partSize + ","
                + "\"installedSize\":20,\"sha256\":\"" + SHA + "\","
                + "\"url\":\"https://example.com/equestria.zip\","
                + "\"parts\":[{\"name\":\"equestria.zip.part00\",\"size\":" + partSize
                + ",\"sha256\":\"" + SHA + "\",\"url\":\"https://example.com/equestria.zip.part00\"}]}]}";
    }
}
