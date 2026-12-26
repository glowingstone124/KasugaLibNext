package cn.kycraft.lattice.registration.minecraft.block.shape;

import cn.kycraft.lattice.geometry.Shape;

import java.util.Objects;

/**
 * A per-state slot instruction interpreted while {@link BlockShapeBindings} compiles a plan. Missing selections permit the slot's derivation; native selections delegate; explicit empty geometry is a handled result.
 */
public sealed interface ShapeSelection
        permits ShapeSelection.Missing,
                ShapeSelection.Native,
                ShapeSelection.Empty,
                ShapeSelection.Geometry,
                ShapeSelection.Alias {

    /**
     * Shared marker for an unspecified slot, allowing the binding compiler's default derivation.
     */
    ShapeSelection MISSING = new Missing();
    /**
     * Shared marker for delegating the query to Minecraft even where the slot would normally derive geometry.
     */
    ShapeSelection NATIVE = new Native();
    /**
     * Shared explicit empty result, distinct from a missing or delegated slot.
     */
    ShapeSelection EMPTY = new Empty();

    /**
     * Selects immutable block-local geometry to convert when the plan is installed.
     *
     * @param shape host-neutral geometry
     * @return selection holding the supplied shape
     * @throws NullPointerException if the shape is null
     */
    static ShapeSelection geometry(Shape shape) {
        return new Geometry(shape);
    }

    /**
     * Resolves geometry through another slot of the same state binding.
     *
     * @param target source slot in this state
     * @return directed alias to the target
     * @throws NullPointerException if the target is null
     */
    static ShapeSelection alias(ShapeSlot target) {
        return new Alias(target);
    }

    /**
     * Selects the host's original query implementation.
     *
     * @return the shared native marker
     */
    static ShapeSelection nativeBinding() {
        return NATIVE;
    }

    /**
     * Selects an empty voxel shape rather than invoking the host fallback.
     *
     * @return the shared empty marker
     */
    static ShapeSelection empty() {
        return EMPTY;
    }

    /**
     * An unspecified slot. The compiler may derive support from collision or occlusion from outline; other unresolved slots use their native query.
     */
    record Missing() implements ShapeSelection {}

    /**
     * Deliberate delegation to the native query for this slot.
     */
    record Native() implements ShapeSelection {}

    /**
     * An explicitly bound shape with no occupied volume.
     */
    record Empty() implements ShapeSelection {}

    /**
     * Geometry to convert into Minecraft voxel units when the block plan is compiled.
     *
     * @param shape immutable geometry in block-local units
     */
    record Geometry(Shape shape) implements ShapeSelection {
        /**
         * Keeps the supplied immutable shape.
         *
         * @param shape shape for this slot
         * @throws NullPointerException if the shape is null
         */
        public Geometry {
            Objects.requireNonNull(shape, "shape");
        }
    }

    /**
     * Reference to another slot's geometry in the same state; alias cycles are rejected when the plan is installed.
     *
     * @param target referenced slot
     */
    record Alias(ShapeSlot target) implements ShapeSelection {
        /**
         * Keeps the slot to follow during compilation.
         *
         * @param target slot providing geometry
         * @throws NullPointerException if the target is null
         */
        public Alias {
            Objects.requireNonNull(target, "target");
        }
    }
}
