package cn.kycraft.lattice.rendering.effect.particle;

/** Owned reference to one particle instance in a group. */
public interface ParticleHandle {
    /**
     * Identifies this membership within its group.
     *
     * @return the group-assigned ID
     */
    long id();

    /**
     * Returns the live particle held by this membership, not a snapshot.
     *
     * @return the original particle instance
     */
    ParticleInstance instance();

    /**
     * Reports whether this handle still represents an active membership.
     *
     * @return false once the entry is removed or its group is cleared
     */
    boolean isActive();

    /**
     * Removes this membership without removing other entries that refer to the same particle.
     *
     * @return true if this call deactivated the entry; false otherwise
     */
    boolean remove();
}
