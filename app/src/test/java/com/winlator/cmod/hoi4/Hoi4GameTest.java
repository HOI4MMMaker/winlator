package com.winlator.cmod.hoi4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class Hoi4GameTest {
    @Test
    public void dxvkConfigJoinsOptionsWithoutSpaces() {
        String config = Hoi4Game.dxvkConfig(4, true);
        assertEquals("dxgi.maxFrameLatency=1"
                + ";dxvk.numCompilerThreads=4"
                + ";dxvk.zeroMappedMemory=False"
                + ";dxvk.zeroShaderScratchMemory=False", config);
        assertFalse(config.contains(" "));
    }

    @Test
    public void dxvkConfigAlwaysSetsFrameLatency() {
        assertEquals("dxgi.maxFrameLatency=1", Hoi4Game.dxvkConfig(0, false));
        assertEquals("dxgi.maxFrameLatency=1"
                        + ";dxvk.zeroMappedMemory=False;dxvk.zeroShaderScratchMemory=False",
                Hoi4Game.dxvkConfig(0, true));
        assertEquals("dxgi.maxFrameLatency=1;dxvk.numCompilerThreads=2",
                Hoi4Game.dxvkConfig(2, false));
    }

    @Test
    public void bigCoreListPicksFastestCluster() {
        // 4 little (capacity 379) + 4 big (capacity 1024), as on the test phone.
        assertEquals("4,5,6,7",
                Hoi4Game.bigCoreList(new int[]{379, 379, 379, 379, 1024, 1024, 1024, 1024}));
        // Prime cores above the big cluster.
        assertEquals("6,7",
                Hoi4Game.bigCoreList(new int[]{379, 379, 512, 512, 512, 512, 1024, 1024}));
    }

    @Test
    public void bigCoreListEmptyWhenUniformOrUnknown() {
        assertEquals("", Hoi4Game.bigCoreList(new int[]{512, 512, 512, 512}));
        assertEquals("", Hoi4Game.bigCoreList(new int[0]));
        assertEquals("", Hoi4Game.bigCoreList(null));
    }

    @Test
    public void baseEnvHasEsyncAndNoDxvkConfig() {
        assertTrue(Hoi4Game.ENV_VARS.contains("WINEESYNC=1"));
        assertFalse(Hoi4Game.ENV_VARS.contains("DXVK_CONFIG"));
    }
}
