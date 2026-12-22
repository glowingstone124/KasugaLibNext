package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Vector3f;

/**
 * Builds bone target {@link Transform}s by composing local operations on an identity transform.
 * Rotation angles are in degrees. {@link #build()} makes a snapshot, leaving the builder
 * available for further operations.
 */
public final class TransformBuilder {

    private final Transform transform = new Transform();

    private TransformBuilder() {}

    /**
     * Starts a new builder with the identity transform.
     *
     * @return an independent builder
     */
    public static TransformBuilder create() {
        return new TransformBuilder();
    }

    /**
     * Composes a translation in the current local coordinates.
     *
     * @param x offset along the local X axis
     * @param y offset along the local Y axis
     * @param z offset along the local Z axis
     * @return this builder
     */
    public TransformBuilder translate(float x, float y, float z) {
        transform.translate(x, y, z);
        return this;
    }

    /**
     * Composes a local translation using the vector's current components.
     *
     * @param offset local offset, read during this call
     * @return this builder
     */
    public TransformBuilder translate(Vector3f offset) {
        transform.translate(offset);
        return this;
    }

    /**
     * Composes a rotation about the local X axis.
     *
     * @param degrees signed angle in degrees
     * @return this builder
     */
    public TransformBuilder rotateX(float degrees) {
        transform.rotate(degrees, 0f, 0f, true);
        return this;
    }

    /**
     * Composes a rotation about the local Y axis.
     *
     * @param degrees signed angle in degrees
     * @return this builder
     */
    public TransformBuilder rotateY(float degrees) {
        transform.rotate(0f, degrees, 0f, true);
        return this;
    }

    /**
     * Composes a rotation about the local Z axis.
     *
     * @param degrees signed angle in degrees
     * @return this builder
     */
    public TransformBuilder rotateZ(float degrees) {
        transform.rotate(0f, 0f, degrees, true);
        return this;
    }

    /**
     * Composes a scale along the current local axes.
     *
     * @param x scale factor along the local X axis
     * @param y scale factor along the local Y axis
     * @param z scale factor along the local Z axis
     * @return this builder
     * @throws IllegalArgumentException if a scale factor is not finite
     */
    public TransformBuilder scale(float x, float y, float z) {
        transform.scale(x, y, z);
        return this;
    }

    /**
     * Copies the current transform and its normal matrix while retaining the
     * builder's state for further operations or snapshots.
     *
     * @return a mutable transform independent of this builder and its earlier snapshots
     */
    public Transform build() {
        return transform.copy();
    }
}
