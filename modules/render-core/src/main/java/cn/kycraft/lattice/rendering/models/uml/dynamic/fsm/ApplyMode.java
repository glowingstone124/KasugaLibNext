package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import com.mojang.serialization.Codec;

/** How a bone-channel target is applied when flushing a blended pose to the skeleton. */
public enum ApplyMode {
    /** Replace the bone's transform entirely. */
    REPLACE("replace"),
    /** Multiply onto the current transform (additive bone delta). */
    MULTIPLY("multiply"),
    /** Add a translation delta onto the current transform. */
    ADD("add");

    /**
     * String codec for apply modes. Writes the lowercase {@linkplain #serialName() serialized name}
     * and resolves input with {@link #byName(String)}. An unrecognized string selects {@link #REPLACE}.
     */
    public static final Codec<ApplyMode> CODEC = Codec.STRING.xmap(ApplyMode::byName, m -> m.serialName);

    private final String serialName;

    ApplyMode(String serialName) {
        this.serialName = serialName;
    }

    /**
     * Returns the lowercase identifier written by {@link #CODEC}.
     *
     * @return this mode's serialized identifier: {@code replace}, {@code multiply} or {@code add}
     */
    public String serialName() {
        return serialName;
    }

    /**
     * Resolves an apply mode by its exact, case-sensitive serialized identifier.
     *
     * @param name the serialized identifier, or {@code null} to select the default
     * @return the matching mode, or {@link #REPLACE} for a null or unrecognized identifier
     */
    public static ApplyMode byName(String name) {
        if (name == null) {
            return REPLACE;
        }
        for (ApplyMode mode : values()) {
            if (mode.serialName.equals(name)) {
                return mode;
            }
        }
        return REPLACE;
    }
}
