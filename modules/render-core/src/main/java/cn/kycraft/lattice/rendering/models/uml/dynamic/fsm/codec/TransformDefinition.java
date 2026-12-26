package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.joml.Vector3f;

import java.util.List;
import java.util.Optional;

/**
 * Data-driven transform target for a bone. Angles are in degrees.
 *
 * <p>The record retains the supplied mutable vectors. Copy a component before changing it
 * independently of other users of this target.
 *
 * @param translate the X, Y and Z translation components
 * @param rotate the X, Y and Z Euler angles in degrees
 * @param scale the per-axis scale factors
 */
public record TransformDefinition(
        Vector3f translate,
        Vector3f rotate,
        Vector3f scale
) {

    /**
     * Encodes and decodes a list of exactly three floats in X, Y, Z order.
     * Each decoded list creates a new mutable vector.
     */
    public static final Codec<Vector3f> VEC3F_CODEC = Codec.FLOAT.listOf(3, 3).xmap(
            list -> new Vector3f(list.get(0), list.get(1), list.get(2)),
            vec -> List.of(vec.x, vec.y, vec.z)
    );

    /**
     * Shared identity target with zero translation and rotation and unit scale.
     * Use it as a read-only template, or copy its component vectors before editing them.
     */
    public static final TransformDefinition IDENTITY = new TransformDefinition(new Vector3f(), new Vector3f(), new Vector3f(1f, 1f, 1f));

    /**
     * Reads and writes the optional {@code translate}, {@code rotate} and {@code scale} fields.
     * Missing fields get zero translation or rotation, or unit scale, as appropriate.
     * Targets decoded with a missing field share that field's default vector; copy the vector to edit it
     * independently. Encoding omits a field equal to its default.
     */
    public static final Codec<TransformDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            VEC3F_CODEC.optionalFieldOf("translate", new Vector3f()).forGetter(TransformDefinition::translate),
            VEC3F_CODEC.optionalFieldOf("rotate", new Vector3f()).forGetter(TransformDefinition::rotate),
            VEC3F_CODEC.optionalFieldOf("scale", new Vector3f(1f, 1f, 1f)).forGetter(TransformDefinition::scale)
    ).apply(instance, TransformDefinition::new));

    /**
     * Creates a target from optional vectors. Present vectors are retained; each missing component gets
     * a fresh vector with its default value.
     *
     * @param translate the translation vector, or empty for a zero vector
     * @param rotate the Euler angles in degrees, or empty for a zero vector
     * @param scale the per-axis scale, or empty for a unit vector
     * @throws NullPointerException if any optional is null
     */
    public TransformDefinition(Optional<Vector3f> translate, Optional<Vector3f> rotate, Optional<Vector3f> scale) {
        this(translate.orElse(new Vector3f()), rotate.orElse(new Vector3f()), scale.orElse(new Vector3f(1f, 1f, 1f)));
    }
}
