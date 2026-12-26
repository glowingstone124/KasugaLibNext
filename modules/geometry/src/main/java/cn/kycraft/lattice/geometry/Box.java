package cn.kycraft.lattice.geometry;

/**
 * One immutable axis-aligned solid in block units.
 *
 * <p>Every extent is positive. Use {@link #fromPixels} for authoring coordinates.</p>
 *
 * @param minX lower X face in block units
 * @param minY lower Y face in block units
 * @param minZ lower Z face in block units
 * @param maxX upper X face in block units
 * @param maxY upper Y face in block units
 * @param maxZ upper Z face in block units
 */
public record Box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
    /**
     * Creates a solid using block coordinates; signed zero is normalized.
     *
     * @param minX lower X face
     * @param minY lower Y face
     * @param minZ lower Z face
     * @param maxX upper X face
     * @param maxY upper Y face
     * @param maxZ upper Z face
     * @throws GeometryException if a coordinate is nonfinite, outside ±4096 blocks, or if any extent is not strictly positive
     */
    public Box {
        minX = GeometrySupport.blockCoordinate(minX, "minX");
        minY = GeometrySupport.blockCoordinate(minY, "minY");
        minZ = GeometrySupport.blockCoordinate(minZ, "minZ");
        maxX = GeometrySupport.blockCoordinate(maxX, "maxX");
        maxY = GeometrySupport.blockCoordinate(maxY, "maxY");
        maxZ = GeometrySupport.blockCoordinate(maxZ, "maxZ");
        GeometrySupport.validateBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Converts six authoring-pixel values to block units after checking raw range and binary32
     * narrowing. Degenerate values are rejected instead of being expanded.
     *
     * @param minX lower X coordinate in pixels
     * @param minY lower Y coordinate in pixels
     * @param minZ lower Z coordinate in pixels
     * @param maxX upper X coordinate in pixels
     * @param maxY upper Y coordinate in pixels
     * @param maxZ upper Z coordinate in pixels
     * @return the box in block units, at 16 input pixels per block
     * @throws GeometryException if a coordinate is nonfinite or outside ±65,536 pixels, or an extent fails to stay positive through conversion
     */
    public static Box fromPixels(
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ
    ) {
        validateRawPixels(minX, minY, minZ, maxX, maxY, maxZ);
        float narrowMinX = narrowPixel(minX, "minX");
        float narrowMinY = narrowPixel(minY, "minY");
        float narrowMinZ = narrowPixel(minZ, "minZ");
        float narrowMaxX = narrowPixel(maxX, "maxX");
        float narrowMaxY = narrowPixel(maxY, "maxY");
        float narrowMaxZ = narrowPixel(maxZ, "maxZ");
        GeometrySupport.validateBox(narrowMinX, narrowMinY, narrowMinZ,
                narrowMaxX, narrowMaxY, narrowMaxZ);
        return new Box(
                GeometrySupport.pixelToBlock(narrowMinX, "minX"),
                GeometrySupport.pixelToBlock(narrowMinY, "minY"),
                GeometrySupport.pixelToBlock(narrowMinZ, "minZ"),
                GeometrySupport.pixelToBlock(narrowMaxX, "maxX"),
                GeometrySupport.pixelToBlock(narrowMaxY, "maxY"),
                GeometrySupport.pixelToBlock(narrowMaxZ, "maxZ")
        );
    }

    /**
     * Measures the solid rather than its surface area.
     * @return the product of the three side lengths in cubic blocks
     */
    public double volume() {
        return (double) (maxX - minX) * (maxY - minY) * (maxZ - minZ);
    }

    /**
     * Tests membership in the closed box, including its faces, edges and corners.
     * @param x block-local X coordinate
     * @param y block-local Y coordinate
     * @param z block-local Z coordinate
     * @return whether each coordinate lies between its two faces, inclusive
     */
    public boolean contains(float x, float y, float z) {
        return x >= minX && x <= maxX
                && y >= minY && y <= maxY
                && z >= minZ && z <= maxZ;
    }

    /**
     * Uses the same inclusive bounds as {@link #contains(float, float, float)}.
     * @param point point in block-local coordinates
     * @return whether the point lies inside or on the box
     * @throws NullPointerException if the point is null
     */
    public boolean contains(Point point) {
        return contains(point.x(), point.y(), point.z());
    }

    /**
     * Tests for a shared solid interior rather than contact between boundaries.
     *
     * @param other the solid to compare against
     * @return whether the interiors overlap on all three axes; contact at a face, edge or point does not count
     */
    public boolean overlapsVolume(Box other) {
        return minX < other.maxX && maxX > other.minX
                && minY < other.maxY && maxY > other.minY
                && minZ < other.maxZ && maxZ > other.minZ;
    }

    /**
     * Builds the axis-aligned envelope for this box.
     *
     * @return the nonempty envelope of this solid
     */
    public Bounds bounds() {
        return Bounds.of(this);
    }

    private static void validateRawPixels(
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ
    ) {
        validateRawPixel(minX, "minX");
        validateRawPixel(minY, "minY");
        validateRawPixel(minZ, "minZ");
        validateRawPixel(maxX, "maxX");
        validateRawPixel(maxY, "maxY");
        validateRawPixel(maxZ, "maxZ");
        GeometrySupport.requirePositive((float) minX, (float) maxX, "X");
        GeometrySupport.requirePositive((float) minY, (float) maxY, "Y");
        GeometrySupport.requirePositive((float) minZ, (float) maxZ, "Z");
    }

    private static void validateRawPixel(double value, String name) {
        if (!Double.isFinite(value) || Math.abs(value) > GeometrySupport.MAX_PIXEL_COORDINATE) {
            throw new GeometryException(name + " must be finite and within +/-"
                    + GeometrySupport.MAX_PIXEL_COORDINATE + " pixels: " + value);
        }
    }

    private static float narrowPixel(double value, String name) {
        float narrowed = (float) value;
        if (!Float.isFinite(narrowed) || Math.abs(narrowed) > GeometrySupport.MAX_PIXEL_COORDINATE) {
            throw new GeometryException(name + " cannot be represented as a supported float pixel: "
                    + value);
        }
        return GeometrySupport.normalizeZero(narrowed);
    }
}
