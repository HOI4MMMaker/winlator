package com.winlator.cmod.hoi4;

/** Progress callback used while copying or extracting game files. */
public interface Hoi4Progress {
    /**
     * @param done  bytes processed so far
     * @param total total bytes if known, otherwise 0
     * @param name  current file or stage name, may be empty
     */
    void onProgress(long done, long total, String name);
}
