package cn.kycraft.lattice.rendering.models.mc.scene;

/**
 * Immutable display layout. Layer coordinates always belong to the source's local frame.
 *
 * @param axis layer axis
 * @param firstLayer first included layer
 * @param lastLayer last included layer
 * @param separation displacement between layers
 */
public record LayerLayout(Axis axis, int firstLayer, int lastLayer, double separation) {
    /**
     * All Y layers are visible with zero extra spacing.
     */
    public static final LayerLayout ASSEMBLED = new LayerLayout(Axis.Y, Integer.MIN_VALUE, Integer.MAX_VALUE, 0);

    /**
     * Selects the integer source coordinate used for grouping and layout.
     */
    public enum Axis {
        /** Group layers by the X coordinate. */
        X,
        /** Group layers by the Y coordinate. */
        Y,
        /** Group layers by the Z coordinate. */
        Z;

        /**
         * Selects the component corresponding to this axis.
         *
         * @param x source-local X coordinate
         * @param y source-local Y coordinate
         * @param z source-local Z coordinate
         * @return the selected component
         */
        public int coordinate(int x, int y, int z) {
            return switch (this) { case X -> x; case Y -> y; case Z -> z; };
        }
    }

    /**
     * Checks the range and spacing, then stores the immutable layout.
     *
     * @param axis source-local coordinate used to index layers
     * @param firstLayer first visible coordinate, inclusive
     * @param lastLayer last visible coordinate, inclusive
     * @param separation extra blocks of spacing for each unit of source-layer separation
     * @throws NullPointerException if the axis is null
     * @throws IllegalArgumentException if the range is reversed or spacing is negative or nonfinite
     */
    public LayerLayout {
        java.util.Objects.requireNonNull(axis, "axis");
        if (firstLayer > lastLayer) throw new IllegalArgumentException("Layer range must be ordered");
        if (!Double.isFinite(separation) || separation < 0)
            throw new IllegalArgumentException("Layer separation must be finite and nonnegative");
    }

    /**
     * Returns a layout with a replacement visible interval and the original axis and spacing.
     *
     * @param first lowest included layer
     * @param last highest included layer
     * @return the new layout
     * @throws IllegalArgumentException if the interval is reversed
     */
    public LayerLayout range(int first, int last) { return new LayerLayout(axis, first, last, separation); }
    /**
     * Changes the grouping axis while preserving the numeric range and spacing.
     *
     * @param value replacement source-local axis
     * @return the new layout
     * @throws NullPointerException if the axis is null
     */
    public LayerLayout axis(Axis value) { return new LayerLayout(value, firstLayer, lastLayer, separation); }
    /**
     * Changes the extra display spacing while preserving the selected range and axis.
     *
     * @param value finite, nonnegative spacing in blocks per source-layer unit
     * @return the new layout
     * @throws IllegalArgumentException if the spacing is negative or nonfinite
     */
    public LayerLayout separation(double value) { return new LayerLayout(axis, firstLayer, lastLayer, value); }
    /**
     * Tests both endpoints of the selected closed interval.
     *
     * @param layer source-local coordinate to test
     * @return whether the layer lies between the first and last visible coordinates, inclusive
     */
    public boolean includes(int layer) { return layer >= firstLayer && layer <= lastLayer; }

    /**
     * Computes the additional displacement relative to the supplied source origin without mutating geometry or clipping to the visible interval.
     *
     * @param layer source-local layer coordinate
     * @param sourceFirstLayer source origin at which the extra displacement is zero
     * @return the signed difference in layer coordinates multiplied by the spacing, in blocks
     * @throws IllegalArgumentException if the displacement is nonfinite
     */
    public double offset(int layer, int sourceFirstLayer) {
        double value = ((double) layer - sourceFirstLayer) * separation;
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Layer displacement exceeds finite range");
        return value;
    }
}
