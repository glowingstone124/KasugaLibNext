package cn.kycraft.lattice.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/** SoundBuffer uploads synchronously. Keep one small, reusable direct buffer per voice. */
final class PcmStream implements AudioStream {
    // Channel queues four reads ahead and services processed buffers on each game tick.
    // 4 × 32 ms covers two ticks of scheduling jitter without queuing seconds of stale audio.
    static final int BLOCK = PcmSource.SAMPLE_RATE * 32 / 1000;
    private static final AudioFormat FORMAT = new AudioFormat(PcmSource.SAMPLE_RATE,16,1,true,
            ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN);
    private final float[] samples = new float[BLOCK];
    private final ByteBuffer pcm = ByteBuffer.allocateDirect(Short.BYTES * BLOCK).order(ByteOrder.nativeOrder());
    private final PcmSource source;
    private volatile boolean finished;

    PcmStream(PcmSource source) { this.source = Objects.requireNonNull(source); }

    @Override public AudioFormat getFormat() { return FORMAT; }

    @Override public ByteBuffer read(int bytes) throws IOException {
        if (finished) return null;
        int frames = Math.min(BLOCK,bytes / Short.BYTES);
        if (frames <= 0) throw new IOException("A PCM read needs room for at least one sample");
        int got;
        try {
            got = source.render(samples,frames);
        } catch (RuntimeException failure) {
            finished = true;
            throw new IOException("PCM source failed",failure);
        }
        if (got < 0 || got > frames) {
            finished = true;
            throw new IOException("PCM source returned " + got + " frames for a " + frames + " frame request");
        }
        if (got == 0 || finished) {
            finished = true;
            return null;
        }
        pcm.clear();
        for (int i = 0; i < got; i++) {
            float amplitude = samples[i];
            int value = Float.isFinite(amplitude) ? Math.round(amplitude * 32768) : 0;
            pcm.putShort((short) Math.clamp(value,Short.MIN_VALUE,Short.MAX_VALUE));
        }
        return pcm.flip();
    }

    @Override public void close() { finished = true; }
}
