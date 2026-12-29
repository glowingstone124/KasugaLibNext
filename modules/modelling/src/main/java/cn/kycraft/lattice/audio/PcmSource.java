package cn.kycraft.lattice.audio;

/**
 * Supplies one positional voice with mono PCM. Create a separate source for
 * each voice and keep its oscillator, filter and envelope state on the sound
 * thread. Publish controls from the client thread as immutable snapshots.
 */
@FunctionalInterface
public interface PcmSource {
    /** Samples per second for every callback, independent of the output device. */
    int SAMPLE_RATE = 48_000;

    /**
     * Fills a borrowed block on the Minecraft sound thread. Each sample is a linear
     * amplitude in [-1, 1]. Finish the block without blocking, performing I/O, or
     * accessing the game world. The player can close the voice between any two calls.
     *
     * @param samples destination starting at index zero, valid only during this call
     * @param frames requested mono sample count, positive and at most the array length
     * @return the number written, up to frames, or zero to end the voice permanently
     */
    int render(float[] samples, int frames);
}
