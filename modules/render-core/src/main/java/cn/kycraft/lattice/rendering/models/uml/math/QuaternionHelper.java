package cn.kycraft.lattice.rendering.models.uml.math;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Builds model rotation quaternions from Euler angles in an explicit axis order. */
public class QuaternionHelper {

    /** Shared zero vector; copy it before applying in-place JOML operations. */
    public static final Vector3f ZERO = new Vector3f(0, 0, 0);

    /**
     * Composes the rotations as the matrix product {@code Rx * Ry * Rz}.
     *
     * @param x rotation about X
     * @param y rotation about Y
     * @param z rotation about Z
     * @param degrees whether the angles are in degrees rather than radians
     * @return a new quaternion for the XYZ composition
     */
    public static Quaternionf fromXYZAngle(float x, float y, float z, boolean degrees) {
        return fromXYZAngle(x, y, z, degrees, new Quaternionf());
    }

    /**
     * Overwrites a caller-owned quaternion with the matrix composition {@code Rx * Ry * Rz}. The prior destination rotation is replaced rather than multiplied.
     *
     * @param x rotation about the X axis
     * @param y rotation about the Y axis
     * @param z rotation about the Z axis
     * @param degrees whether all three input angles are in degrees rather than radians
     * @param destination quaternion to overwrite
     * @return the supplied destination
     */
    public static Quaternionf fromXYZAngle(float x, float y, float z, boolean degrees, Quaternionf destination) {
        if (degrees) {
            x = (float) Math.toRadians(x);
            y = (float) Math.toRadians(y);
            z = (float) Math.toRadians(z);
        }
        float i, j, k, r;
        float f = sin(0.5F * x);
        float f1 = cos(0.5F * x);
        float f2 = sin(0.5F * y);
        float f3 = cos(0.5F * y);
        float f4 = sin(0.5F * z);
        float f5 = cos(0.5F * z);

        i = f * f3 * f5 + f1 * f2 * f4;
        j = f1 * f2 * f5 - f * f3 * f4;
        k = f * f2 * f5 + f1 * f3 * f4;
        r = f1 * f3 * f5 - f * f2 * f4;

        return destination.set(i, j, k, r);
    }

    /**
     * Builds a quaternion for the matrix product {@code Rx * Ry * Rz}.
     *
     * @param x rotation about X in radians
     * @param y rotation about Y in radians
     * @param z rotation about Z in radians
     * @return a new quaternion for the XYZ composition
     */
    public static Quaternionf fromXYZRadians(float x, float y, float z) {
        return fromXYZAngle(x, y, z, false);
    }

    /**
     * Builds a quaternion for the matrix product {@code Rx * Ry * Rz}.
     *
     * @param x rotation about X in degrees
     * @param y rotation about Y in degrees
     * @param z rotation about Z in degrees
     * @return a new quaternion for the XYZ composition
     */
    public static Quaternionf fromXYZDegrees(float x, float y, float z) {
        return fromXYZAngle(x, y, z, true);
    }

    /**
     * Builds a quaternion for the matrix product {@code Rx * Ry * Rz}.
     *
     * @param angles X, Y, and Z rotations in degrees, read without modifying the vector
     * @return a new quaternion for the XYZ composition
     */
    public static Quaternionf fromXYZDegrees(Vector3f angles) {
        return fromXYZDegrees(angles.x(), angles.y(), angles.z());
    }

    /**
     * Blockbench/Minecraft Euler order: the matrix product {@code Rz * Ry * Rx}.
     *
     * <p>{@code .bbmodel} groups, cubes and animation channels use this order. It is the composition
     * Blockbench applies to those nodes through three.js {@code Euler.order = "ZYX"}, the order Minecraft's
     * {@code ModelPart} multiplies its {@code ZP}/{@code YP}/{@code XP} rotations in, and the order
     * {@code RotHelper.rotation} composes Bedrock cube rotations in. Native {@code mesh} elements are the
     * exception: Blockbench 5.2.2 leaves their preview objects at three.js' default {@code XYZ} order.
     * {@link #fromXYZDegrees(float, float, float)} matches JOML's {@code rotationXYZ}; the two orders differ for a rotation that
     * spans more than one axis. Single-axis rotations are unaffected by the order.
     *
     * @param x rotation about X
     * @param y rotation about Y
     * @param z rotation about Z
     * @param degrees whether the angles are in degrees rather than radians
     * @return a new quaternion for the ZYX composition
     */
    public static Quaternionf fromZYXAngle(float x, float y, float z, boolean degrees) {
        return new Quaternionf()
                .mul(fromXYZAngle(0.0f, 0.0f, z, degrees))
                .mul(fromXYZAngle(0.0f, y, 0.0f, degrees))
                .mul(fromXYZAngle(x, 0.0f, 0.0f, degrees));
    }

    /**
     * Builds a quaternion for the matrix product {@code Rz * Ry * Rx}.
     *
     * @param x rotation about X in radians
     * @param y rotation about Y in radians
     * @param z rotation about Z in radians
     * @return a new quaternion for the ZYX composition
     */
    public static Quaternionf fromZYXRadians(float x, float y, float z) {
        return fromZYXAngle(x, y, z, false);
    }

    /**
     * Builds a quaternion for the matrix product {@code Rz * Ry * Rx}.
     *
     * @param x rotation about X in degrees
     * @param y rotation about Y in degrees
     * @param z rotation about Z in degrees
     * @return a new quaternion for the ZYX composition
     */
    public static Quaternionf fromZYXDegrees(float x, float y, float z) {
        return fromZYXAngle(x, y, z, true);
    }

    /**
     * Builds a quaternion for the matrix product {@code Rz * Ry * Rx}.
     *
     * @param angles X, Y, and Z rotations in degrees, read without modifying the vector
     * @return a new quaternion for the ZYX composition
     */
    public static Quaternionf fromZYXDegrees(Vector3f angles) {
        return fromZYXDegrees(angles.x(), angles.y(), angles.z());
    }

    /**
     * Evaluates the sine in radians and narrows the result to a float.
     *
     * @param angle angle in radians
     * @return the sine of the supplied angle
     */
    public static float sin(float angle) {
        return (float) Math.sin(angle);
    }

    /**
     * Evaluates the cosine in radians and narrows the result to a float.
     *
     * @param angle angle in radians
     * @return the cosine of the supplied angle
     */
    public static float cos(float angle) {
        return (float) Math.cos(angle);
    }

    /**
     * Evaluates the tangent in radians and narrows the result to a float.
     *
     * @param angle angle in radians
     * @return the tangent of the supplied angle
     */
    public static float tan(float angle) {
        return (float) Math.tan(angle);
    }
}
