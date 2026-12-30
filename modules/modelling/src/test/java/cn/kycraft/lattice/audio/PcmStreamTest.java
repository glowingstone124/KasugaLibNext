package cn.kycraft.lattice.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PcmStreamTest {
    @Test void boundsWorkAndUsesNativeMono() throws IOException {
        PcmStream stream = new PcmStream((out,count) -> {
            Arrays.fill(out,0,count,.25f);
            return count;
        });
        assertEquals(1, stream.getFormat().getChannels());
        assertEquals(48_000, stream.getFormat().getSampleRate());
        assertEquals(16, stream.getFormat().getSampleSizeInBits());
        ByteBuffer first = stream.read(96000);
        assertTrue(first.isDirect());
        assertEquals(ByteOrder.nativeOrder(), first.order());
        assertEquals(PcmStream.BLOCK * 2, first.remaining());
        assertEquals(8192, first.getShort());
        assertSame(first, stream.read(11));
        assertEquals(10, first.remaining());
        stream.close();
        assertNull(stream.read(256));
    }

    @Test void saturatesAndEndsOnce() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        PcmStream stream = new PcmStream((out,count) -> {
            if (calls.incrementAndGet() > 1) return 0;
            out[0] = -2;
            out[1] = 1;
            out[2] = Float.NaN;
            out[3] = Float.POSITIVE_INFINITY;
            out[4] = -.5f;
            return 5;
        });
        ByteBuffer frame = stream.read(96);
        assertEquals(10, frame.remaining());
        assertEquals(Short.MIN_VALUE, frame.getShort());
        assertEquals(Short.MAX_VALUE, frame.getShort());
        assertEquals(0, frame.getShort());
        assertEquals(0, frame.getShort());
        assertEquals(-16384, frame.getShort());
        assertNull(stream.read(96));
        assertNull(stream.read(96));
        assertEquals(2, calls.get());
    }

    @Test void faultyProducerIsIsolated() throws IOException {
        PcmStream bad = new PcmStream((out,count) -> count + 1);
        assertThrows(IOException.class, () -> bad.read(128));
        assertNull(bad.read(128));
        PcmStream throwsOnSoundThread = new PcmStream((out,count) -> { throw new ArithmeticException(); });
        assertThrows(IOException.class, () -> throwsOnSoundThread.read(128));
        assertNull(throwsOnSoundThread.read(128));
    }
}
