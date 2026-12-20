package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.List;
import java.util.Objects;
import org.joml.Vector3f;

/**
 * Snapshot of the solver variables compiled from an IK joint definition.
 * {@link JointDefinition#resolveDof()} emits rotation axes first, then translation axes,
 * in X/Y/Z order within each explicitly configured channel, omitting locked axes.
 *
 * @param kind resolved joint classification
 * @param axes immutable list of active axis descriptors, with rotation axes first
 * @param rotationCount number of leading axes that represent rotation
 */
public record ResolvedJointDof(DofKind kind, List<ResolvedAxis> axes, int rotationCount) {
    /**
     * Copies the supplied axis list and records its rotation prefix.
     *
     * @param kind joint classification
     * @param axes active axes with rotation axes preceding translation axes
     * @param rotationCount length of the rotation prefix, from zero through the list size
     * @throws NullPointerException if the kind, list or any axis is null
     * @throws IllegalArgumentException if the rotation prefix length is out of range
     */
    public ResolvedJointDof {
        Objects.requireNonNull(kind, "kind");
        axes = List.copyOf(axes);
        if (rotationCount < 0 || rotationCount > axes.size()) {
            throw new IllegalArgumentException("invalid rotation variable slice");
        }
    }

    /** @return total number of active rotation and translation axes */
    public int activeCount() { return axes.size(); }

    /**
     * Creates a resolved joint using all axes as rotation for revolute or spherical kinds,
     * and all axes as translation for other kinds. Use the explicit prefix constructor
     * for a joint that combines rotation and translation.
     *
     * @param kind joint classification
     * @param axes active axes
     * @throws NullPointerException if the kind, list or any axis is null
     */
    public ResolvedJointDof(DofKind kind, List<ResolvedAxis> axes) {
        this(kind, axes, kind == DofKind.REVOLUTE || kind == DofKind.SPHERICAL ? axes.size() : 0);
    }

    /** @return number of trailing axes that represent translation */
    public int translationCount() { return axes.size() - rotationCount; }
    /** @return immutable rotation slice, empty when there are no rotation variables */
    public List<ResolvedAxis> rotationAxes() { return axes.subList(0, rotationCount); }
    /** @return immutable translation slice, empty when there are no translation variables */
    public List<ResolvedAxis> translationAxes() { return axes.subList(rotationCount, axes.size()); }

    /** Classifies the joint's resolved variable layout or specialized preset. */
    public enum DofKind { REVOLUTE, SPHERICAL, PRISMATIC, MIXED, FIXED, CONE_TWIST, LEGACY }

    /**
     * Describes an active joint axis in bone-local space. Bounds for a limited axis are in
     * radians for rotation and blocks for translation, as determined by the enclosing slice.
     *
     * @param frameAxis zero, one or two for joint-frame X, Y or Z; {@code -1} for an arbitrary preset axis
     * @param boneLocalAxis unit direction; copied on construction and access
     * @param state free or limited
     * @param min finite lower endpoint
     * @param max finite upper endpoint
     */
    public record ResolvedAxis(int frameAxis, Vector3f boneLocalAxis, DofState state, float min, float max) {
        /**
         * Validates the axis descriptor and copies its unit direction.
         *
         * @param frameAxis joint-frame axis index or {@code -1} for a preset direction
         * @param boneLocalAxis finite unit direction in bone space
         * @param state free or limited
         * @param min finite lower endpoint
         * @param max finite upper endpoint
         * @throws IllegalArgumentException if the index, direction or state is invalid,
         *         an endpoint is non-finite, or the lower endpoint exceeds the upper endpoint
         */
        public ResolvedAxis {
            if (frameAxis < -1 || frameAxis > 2 || !IkValidation.unitVector(boneLocalAxis)
                    || state == null || state == DofState.LOCKED || !Float.isFinite(min)
                    || !Float.isFinite(max) || min > max) {
                throw new IllegalArgumentException("invalid resolved DOF axis");
            }
            boneLocalAxis = new Vector3f(boneLocalAxis);
        }

        /** @return independent copy of the bone-local axis direction */
        @Override
        public Vector3f boneLocalAxis() { return new Vector3f(boneLocalAxis); }
    }
}
