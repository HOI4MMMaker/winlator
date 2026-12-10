package com.winlator.cmod.hoi4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class Hoi4DriverConfigTest {
    @Test
    public void freedrenoVariantDropsTheWrapper() {
        String config = Hoi4DriverConfig.config("turnip26.3.0_T30_fd");
        assertTrue(config, config.contains("version=turnip26.3.0_T30;"));
        assertTrue(config, config.contains("adrenotoolsTurnip=0"));
    }

    @Test
    public void wrappedTurnipKeepsTheWrapper() {
        String config = Hoi4DriverConfig.config("turnip26.3.0_T30");
        assertTrue(config, config.contains("version=turnip26.3.0_T30;"));
        assertTrue(config, config.contains("adrenotoolsTurnip=1"));
    }

    @Test
    public void systemNeverLoadsTurnip() {
        assertTrue(Hoi4DriverConfig.config("System").contains("adrenotoolsTurnip=0"));
    }

    @Test
    public void freedrenoSuffixIsStrippedForStorage() {
        assertEquals("turnip26.3.0_T30", Hoi4DriverConfig.baseDriver("turnip26.3.0_T30_fd"));
        assertEquals("turnip26.3.0_T30", Hoi4DriverConfig.baseDriver("turnip26.3.0_T30"));
        assertTrue(Hoi4DriverConfig.isFreedreno("turnip26.3.0_T30_fd"));
        assertFalse(Hoi4DriverConfig.isFreedreno("turnip26.3.0_T30"));
        assertFalse(Hoi4DriverConfig.isFreedreno(null));
    }
}
