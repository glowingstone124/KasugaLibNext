package cn.kycraft.lattice.scene;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;

import java.util.Objects;

/**
 * A world origin in doubles and an origin-relative affine transform. No camera is baked in.
 *
 * @param origin world-space origin
 * @param transform origin-relative affine transform
 */
public record ScenePose(Vec3 origin, Matrix4f transform) {
    /**
     * Copies a read-only matrix into the same normalized representation as the canonical
     * constructor.
     *
     * @param origin finite world origin
     * @param transform finite, invertible affine matrix
     * @throws NullPointerException if either argument is null
     * @throws IllegalArgumentException if the arguments do not define a finite, invertible affine pose
     */
    public ScenePose(Vec3 origin, Matrix4fc transform) { this(origin, new Matrix4f(transform)); }

    /**
     * Validates the origin and matrix, adds the matrix translation to the world origin,
     * and copies the matrix with translation reset to zero.
     *
     * @param origin finite world origin
     * @param transform finite, invertible affine transform, including optional translation
     * @throws NullPointerException if either argument is null
     * @throws IllegalArgumentException if the origin is non-finite or the matrix or its inverse is invalid
     */
    public ScenePose {
        Objects.requireNonNull(origin);
        Objects.requireNonNull(transform);
        if (!Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z)
                || !transform.isFinite() || !transform.isAffine() || transform.determinant() == 0
                || !new Matrix4f(transform).invert().isFinite()) {
            throw new IllegalArgumentException("Scene pose must be finite, affine and invertible");
        }
        // Fold local translation into the double origin before constructing camera-relative floats.
        origin = origin.add(transform.m30(), transform.m31(), transform.m32());
        transform = new Matrix4f(transform).setTranslation(0, 0, 0);
    }

    /**
     * Returns a fresh copy of the normalized matrix. Mutating it leaves the pose unchanged.
     *
     * @return translation-free local-to-world linear transform
     */
    @Override public Matrix4f transform() { return new Matrix4f(transform); }

    /**
     * Subtracts the camera position from the world origin in double precision before
     * building the single-precision draw matrix.
     *
     * @param camera world-space camera origin in blocks
     * @return fresh model-to-camera-relative-space transform
     */
    public Matrix4f relativeTo(Vec3 camera) {
        return new Matrix4f().translation((float) (origin.x - camera.x), (float) (origin.y - camera.y),
                (float) (origin.z - camera.z)).mul(transform);
    }

    /**
     * Places a child in this pose's local frame, applying the parent transform to the
     * child origin and then composing the two linear transforms.
     *
     * @param localOrigin child offset in the parent's coordinate space
     * @param localTransform child's local affine transform
     * @return a new normalized world pose for the child
     */
    public ScenePose compose(Vec3 localOrigin, Matrix4fc localTransform) {
        return new ScenePose(toWorld(localOrigin), new Matrix4f(transform).mul(localTransform));
    }

    /**
     * Transforms a local position and adds this pose's double-precision world origin.
     *
     * @param local point in model coordinates
     * @return point in world coordinates
     */
    public Vec3 toWorld(Vec3 local) {
        var result = new Matrix4d(transform).transformPosition(new Vector3d(local.x, local.y, local.z));
        return origin.add(result.x, result.y, result.z);
    }

    /**
     * Subtracts the world origin and applies the inverse of this pose's linear transform.
     *
     * @param world point in world coordinates
     * @return point in model coordinates
     */
    public Vec3 toLocal(Vec3 world) {
        var result = new Matrix4d(transform).invert().transformPosition(
                new Vector3d(world.x - origin.x, world.y - origin.y, world.z - origin.z));
        return new Vec3(result.x, result.y, result.z);
    }
}
