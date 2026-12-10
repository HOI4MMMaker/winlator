package com.winlator.cmod.hoi4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class Hoi4PerfConfigTest {
    @Test
    public void defaultDxvkIsStockWithoutAsync() {
        String config = Hoi4DxvkConfig.config("", false);
        assertTrue(config, config.contains("version=3.2,"));
        assertTrue(config, config.contains("async=0,asyncCache=0,"));
    }

    @Test
    public void gplAsyncTogglePicksArm64ecBuildWithAsync() {
        String config = Hoi4DxvkConfig.config("", true);
        assertTrue(config, config.contains("version=2.4.1-1-gplasync-arm64ec,"));
        assertTrue(config, config.contains("async=1,asyncCache=1,"));
    }

    @Test
    public void explicitVersionWinsOverToggle() {
        String config = Hoi4DxvkConfig.config("2.4.1", true);
        assertTrue(config, config.contains("version=2.4.1,"));
        assertTrue(config, config.contains("async=0,asyncCache=0,"));

        String gpl = Hoi4DxvkConfig.config("2.4.1-gplasync", false);
        assertTrue(gpl, gpl.contains("version=2.4.1-gplasync,"));
        assertTrue(gpl, gpl.contains("async=1,asyncCache=1,"));
    }

    @Test
    public void nullVersionFallsBackToDefault() {
        assertEquals(Hoi4DxvkConfig.config("", false),
                Hoi4DxvkConfig.config(null, false));
    }
}
