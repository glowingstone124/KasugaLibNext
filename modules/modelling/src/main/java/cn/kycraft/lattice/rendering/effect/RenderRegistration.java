package cn.kycraft.lattice.rendering.effect;

import net.minecraft.resources.ResourceLocation;

/** Common lifecycle and ownership view for every public render registration. */
public interface RenderRegistration extends AutoCloseable {
    /**
     * Returns the registration identifier.
     *
     * @return registration identifier
     */
    ResourceLocation id();

    /**
     * Returns the owner namespace.
     *
     * @return owner namespace
     */
    ResourceLocation owner();

    /**
     * Reports whether the registration remains active.
     *
     * @return {@code true} while the registration is active
     */
    boolean isActive();

    /** Closes the registration and releases its render resources. */
    @Override
    void close();
}
