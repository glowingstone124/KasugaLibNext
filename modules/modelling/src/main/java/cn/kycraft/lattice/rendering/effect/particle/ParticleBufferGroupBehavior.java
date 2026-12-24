package cn.kycraft.lattice.rendering.effect.particle;

import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Allocation-free group update path over reusable packed direct buffers.
 *
 * <p>{@code next} initially contains an exact copy of {@code current}. Controllers mutate or remove
 * entries in {@code next}; the group commits it after the callback returns.</p>
 */
@FunctionalInterface
public interface ParticleBufferGroupBehavior {
    /**
     * Computes the packed phase without changing entry identities or order. Mark rows for removal
     * in the output rather than shifting the remaining IDs. Both buffers belong to the group and
     * are reused.
     *
     * @param current packed input for all active entries, including invisible particles
     * @param next writable buffer initially copied from current
     * @param level client level supplied to the group update
     */
    void update(
            ParticleInstanceBuffer current,
            ParticleInstanceBuffer next,
            ClientLevel level
    );
}
