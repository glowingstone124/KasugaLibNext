package cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.header;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.ContextData;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import lombok.Getter;

/**
 * Describes a PMX model's header: format version, the global byte layout, and two sets
 * of model text. The same header can be attached as model metadata for triangle geometry.
 */
@Getter
public class PmxHeader implements ContextData<PmxHeader>, ModelData {

    /**
     * Decoded four-byte signature, {@code "PMX "} (including the space) for a PMX file.
     */
    public final String signature;
    /**
     * Stored file-format version; the PMX reader accepts the 2.0 and 2.1 formats.
     */
    public final float version;
    /**
     * Unsigned byte count of the global settings block, not the size of the whole header.
     * Use {@link Byte#toUnsignedInt(byte)} for its length as an integer.
     */
    public final byte dataSize;
    /**
     * Parsed global settings, including the text charset, additional vertex attributes
     * and the byte widths of the different file indices.
     */
    public final PmxGlobalInfo info;
    /**
     * Model name decoded from the local-language field using the global text encoding.
     */
    public final String localModelName;
    /**
     * Model name decoded from the English-language field.
     */
    public final String engModelName;
    /**
     * Model description decoded from the local-language comment field.
     */
    public final String localDescription;
    /**
     * Model description decoded from the English-language comment field.
     */
    public final String engDescription;

    /**
     * Stores the supplied header fields and global settings reference. File readers perform
     * format validation before constructing the header.
     *
     * @param signature decoded four-character PMX signature
     * @param version file-format version
     * @param dataSize raw unsigned-byte length of the global settings block
     * @param info decoded settings used to interpret the following data
     * @param localModelName local-language model name
     * @param engModelName English-language model name
     * @param localDescription local-language model description
     * @param engDescription English-language model description
     */
    public PmxHeader(
            String signature,
            float version,
            byte dataSize,
            PmxGlobalInfo info,
            String localModelName,
            String engModelName,
            String localDescription,
            String engDescription
    ) {
        this.signature = signature;
        this.version = version;
        this.dataSize = dataSize;
        this.info = info;
        this.localModelName = localModelName;
        this.engModelName = engModelName;
        this.localDescription = localDescription;
        this.engDescription = engDescription;
    }

    /**
     * Completes this already-decoded header without changing the serial context.
     *
     * @param context context completing this header
     */
    @Override
    public void build(SerialContext<PmxHeader> context) {

    }

    /**
     * Reports the topology of the faces described by PMX surface indices.
     *
     * @return always {@code true}; each face uses three indices
     */
    @Override
    public boolean isMeshTriangles() {
        return true;
    }
}
