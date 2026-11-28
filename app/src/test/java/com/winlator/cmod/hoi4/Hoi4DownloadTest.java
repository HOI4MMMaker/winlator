package com.winlator.cmod.hoi4;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class Hoi4DownloadTest {
    @Test public void requiredFreeCountsRemainingAndInstalled() {
        assertEquals(500 + 500 + Hoi4Download.MARGIN_BYTES,
                Hoi4Download.requiredFree(600, 100, 500));
    }

    @Test public void requiredFreeNeverNegative() {
        assertEquals(500 + Hoi4Download.MARGIN_BYTES,
                Hoi4Download.requiredFree(600, 900, 500));
    }
}
