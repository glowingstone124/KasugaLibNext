package cn.kycraft.lattice.rendering.models.uml.math;

import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import lombok.Setter;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.Objects;

/**
 * Mutable rotation and translation representation used by dual-quaternion skinning.
 * Operators update the receiver. Component getters expose live mutable
 * quaternions, and component setters replace them by reference. Use the copy
 * constructor for independent components.
 */
@Getter
@Setter
public class DualQuaternion {

    private Quaternionf real, dual;

    /**
     * Creates a transform with identity rotation and zero translation.
     */
    public DualQuaternion() {
        this.real = new Quaternionf().identity();
        this.dual = new Quaternionf();
    }

    /**
     * Stores the supplied component references directly.
     * @param real the real quaternion component
     * @param dual the dual quaternion component
     */
    public DualQuaternion(Quaternionf real, Quaternionf dual) {
        this.real = real;
        this.dual = dual;
    }

    /**
     * Builds the dual component from a rotation and translation.
     * @param real the unit rotation quaternion, retained by reference
     * @param translation the translation to encode
     */
    public DualQuaternion(Quaternionf real, Vector3f translation) {
        this.real = real;
        calculateDual(translation);
    }

    /**
     * Extracts and normalizes the rotation and reads the translation from a matrix.
     * @param m the source transform matrix, read without modification
     */
    public DualQuaternion(Matrix4f m) {
        Quaternionf r = new Quaternionf();
        m.getUnnormalizedRotation(r);
        r.normalize();

        Vector3f t = m.getTranslation(new Vector3f());
        this.real = r;
        calculateDual(t);
    }

    /**
     * Copies both quaternion components.
     * @param other the source dual quaternion
     */
    public DualQuaternion(DualQuaternion other) {
        this.real = new Quaternionf(other.real);
        this.dual = new Quaternionf(other.dual);
    }

    private void calculateDual(Vector3f input) {
        this.dual = new Quaternionf(
                input.x * .5f,
                input.y * .5f,
                input.z * .5f, 0
        ).mul(real);
    }

    /**
     * Adds both components to this value without normalizing the result.
     * @param other the components to add
     * @return this dual quaternion
     */
    public DualQuaternion add(DualQuaternion other) {
        this.real.add(other.real);
        this.dual.add(other.dual);
        return this;
    }

    /**
     * Scales both components in place without normalizing the result.
     * @param scalar the component multiplier
     * @return this dual quaternion
     */
    public DualQuaternion mul(float scalar) {
        this.real.mul(scalar);
        this.dual.mul(scalar);
        return this;
    }

    /**
     * Postmultiplies this value by another dual quaternion. For normalized rigid
     * transforms, the right-hand transform is applied to a point first.
     * @param other the right-hand operand
     * @return this dual quaternion
     */
    public DualQuaternion mul(DualQuaternion other) {
        Quaternionf newReal = new Quaternionf(this.real).mul(other.real);
        Quaternionf term1 = new Quaternionf(this.real).mul(other.dual);
        Quaternionf term2 = new Quaternionf(this.dual).mul(other.real);
        Quaternionf newDual = term1.add(term2);
        this.real.set(newReal);
        this.dual.set(newDual);
        return this;
    }

    /**
     * Conjugates the real and dual quaternion components in place.
     * @return this dual quaternion
     */
    public DualQuaternion conjugate() {
        this.real.conjugate();
        this.dual.conjugate();
        return this;
    }

    /**
     * Normalizes the real component and makes the dual component orthogonal to it.
     * A real norm below {@code 1e-6} resets the value to identity rotation and zero dual component.
     * @return this dual quaternion
     */
    public DualQuaternion nomalize() {
        float norm = (float) Math.sqrt(
                real.x() * real.x() +
                real.y() * real.y() +
                real.z() * real.z() +
                real.w() * real.w()
        );
        if (norm < 1e-6f) {
            this.real.identity();
            this.dual.set(0, 0, 0, 0);
            return this;
        }
        real.mul(1 / norm);
        dual.mul(1 / norm);

        float dot =
                real.x() * dual.x() +
                real.y() * dual.y() +
                real.z() * dual.z() +
                real.w() * dual.w();
        dual.set(
                dual.x() - real.x() * dot,
                dual.y() - real.y() * dot,
                dual.z() - real.z() * dot,
                dual.w() - real.w() * dot
        );
        return this;
    }

    /**
     * Applies rotation and translation in place using the current components.
     * @param point the point to transform
     * @return the same point after transformation
     */
    public Vector3f transformPoint(Vector3f point) {
        Quaternionf pQuat = new Quaternionf(point.x(), point.y(), point.z(), 0);
        Quaternionf rotated = new Quaternionf(real).mul(pQuat).mul(new Quaternionf(real).conjugate());
        Quaternionf dualConj = new Quaternionf(dual).mul(new Quaternionf(real).conjugate());
        Quaternionf translation = new Quaternionf(dualConj).mul(2);
        point.set(
                rotated.x() + translation.x(),
                rotated.y() + translation.y(),
                rotated.z() + translation.z()
        );
        return point;
    }

    /**
     * Converts the current components into a matrix.
     * @return a newly allocated rotation and translation matrix
     */
    public Matrix4f toMatrix() {
        Matrix4f matrix4f = new Matrix4f();
        matrix4f.set(this.real);

        Quaternionf conjReal = new Quaternionf(this.real).conjugate();
        Quaternionf transQuat = new Quaternionf(this.dual).mul(conjReal).mul(2.0f);
        matrix4f.m30(transQuat.x());
        matrix4f.m31(transQuat.y());
        matrix4f.m32(transQuat.z());
        matrix4f.m33(1f);
        return matrix4f;
    }

    /**
     * Copies the rotation into the current real component and recomputes the dual component.
     * @param real the unit rotation to copy
     * @param translation the translation to encode
     */
    public void set(Quaternionf real, Vector3f translation) {
        this.real.set(real);
        calculateDual(translation);
    }

    /**
     * Blends weighted components, aligns their signs to the first nonzero-weight
     * rotation, and normalizes the sum. Inputs are read without modification.
     * @param quaternions the influences and their raw weights; zero weights are skipped
     * @return the new blended transform, or identity when the accumulated real norm is below {@code 1e-6}
     */
    public static DualQuaternion blend(Collection<Pair<DualQuaternion, Float>> quaternions) {
        DualQuaternion blended = new DualQuaternion();
        blended.real.set(0, 0, 0, 0);
        blended.dual.set(0, 0, 0, 0);
        Quaternionf reference = null;
        for (Pair<DualQuaternion, Float> pair : quaternions) {
            DualQuaternion dq = pair.getFirst();
            float weight = pair.getSecond();
            if (weight == 0f) continue;
            if (reference == null) reference = dq.real;
            if (reference.dot(dq.real) < 0f) weight = -weight;
            blended.real.set(blended.real.x + dq.real.x * weight, blended.real.y + dq.real.y * weight,
                    blended.real.z + dq.real.z * weight, blended.real.w + dq.real.w * weight);
            blended.dual.set(blended.dual.x + dq.dual.x * weight, blended.dual.y + dq.dual.y * weight,
                    blended.dual.z + dq.dual.z * weight, blended.dual.w + dq.dual.w * weight);
        }
        blended.nomalize();
        return blended;
    }

    @Override
    public String toString() {
        return "DualQuaternion{" +
                "real=" + real +
                ", dual=" + dual +
                '}';
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (!(obj instanceof DualQuaternion other)) return false;
        return real.equals(other.real) && dual.equals(other.dual);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.real, this.dual);
    }
}
