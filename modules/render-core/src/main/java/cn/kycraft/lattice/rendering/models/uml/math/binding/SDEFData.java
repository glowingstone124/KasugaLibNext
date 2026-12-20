package cn.kycraft.lattice.rendering.models.uml.math.binding;

import org.joml.Vector3f;

import java.util.Objects;

/**
 * PMX spherical-deformation inputs in bind-pose model coordinates. Components
 * retain the supplied vectors; copy them before editing data shared by vertices.
 *
 * @param c the SDEF center around which the vertex is rotated
 * @param r0 the radius vector associated with the first bone influence
 * @param r1 the radius vector associated with the second bone influence
 */
public record SDEFData(Vector3f c, Vector3f r0, Vector3f r1) {
    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (!(obj instanceof SDEFData(Vector3f c1, Vector3f r2, Vector3f r3))) return false;
        return c.equals(c1) && r0.equals(r2) && r1.equals(r3);
    }

    @Override
    public int hashCode() {
        return Objects.hash(c, r0, r1);
    }
}
