package cn.kycraft.lattice.rendering.effect.particle;

import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Updates any number of instances from one stable group snapshot. This is the preferred path for
 * uniform fields such as smoke flow, rain, snow and camera-relative weather volumes.
 */
@FunctionalInterface
public interface ParticleGroupBehavior {
    /** The default object-level controller; submits no updates. */
    ParticleGroupBehavior NONE = (group, updates, level) -> {};

    /**
     * Reads the group snapshot and submits changes for its members. A later submission for the
     * same ID replaces an earlier one; a non-null per-instance result can then supersede it.
     *
     * @param group snapshot for this object-level phase
     * @param updates sink for changes to entries in the snapshot
     * @param level client level supplied to the group update
     */
    void update(
            ParticleGroupSnapshot group,
            UpdateSink updates,
            ClientLevel level
    );

    /** Collects requests to change or remove entries in the current group snapshot. */
    @FunctionalInterface
    interface UpdateSink {
        /**
         * Stages one update for a member of the snapshot.
         *
         * @param instanceId ID in this update’s snapshot
         * @param update non-null replacement values or removal request
         */
        void submit(long instanceId, ParticleUpdate update);
    }
}
