package com.winlator.cmod.hoi4;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class Hoi4DeviceTest {
    @Test
    public void detectsOnePlus15() {
        // ro.board.platform=canoe, ro.soc.model=SM8850, ro.product.model=CPH2747
        assertTrue(Hoi4Device.isAdreno7xxOr8xx("canoe sm8850 qti cph2747"));
    }

    @Test
    public void detectsOlderAdreno7xxAnd8xx() {
        assertTrue(Hoi4Device.isAdreno7xxOr8xx("sm8550 kalama"));
        assertTrue(Hoi4Device.isAdreno7xxOr8xx("sm8650 pineapple"));
        assertTrue(Hoi4Device.isAdreno7xxOr8xx("sm8750 sun"));
        assertTrue(Hoi4Device.isAdreno7xxOr8xx("adreno 830"));
    }

    @Test
    public void ignoresOlderAndUnknownDevices() {
        assertFalse(Hoi4Device.isAdreno7xxOr8xx("sm8250 kona"));
        assertFalse(Hoi4Device.isAdreno7xxOr8xx("adreno 650"));
        assertFalse(Hoi4Device.isAdreno7xxOr8xx(""));
        assertFalse(Hoi4Device.isAdreno7xxOr8xx(null));
    }
}
