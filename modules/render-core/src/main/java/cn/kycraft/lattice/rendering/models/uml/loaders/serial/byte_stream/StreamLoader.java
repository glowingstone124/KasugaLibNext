package cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;

import java.nio.ByteBuffer;

/**
 * Decodes one value or section from a serial model loader's byte buffer. A reader
 * participates in a sequence: the next reader receives the position left by this one.
 */
public interface StreamLoader {

    /**
     * Reads its portion of the input starting at the buffer's current position. The
     * concrete reader defines the result type, layout and number of bytes consumed.
     *
     * @param buffer source buffer shared by the decoding sequence
     * @param context serial context for this load
     * @return decoded value or section, as defined by the reader
     */
    Object load(ByteBuffer buffer, SerialContext context);
}
