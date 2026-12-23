package cn.kycraft.lattice.rendering.models.mc.util.box_layer;

import cn.kycraft.lattice.rendering.models.mc.util.Direction;
import lombok.Getter;

/** Describes the four ordered corners of one cube face. */
@Getter
public class FaceInfo {
    
    private final VertexInfo[] corners;
    private final Direction direction;
    
    /** Top cube face. */
    public static final FaceInfo UP = new FaceInfo(
            Direction.UP, 
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MAX_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MAX_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MAX_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MAX_Y, VertexCorner.MIN_Z)
    );
    
    /** Bottom cube face. */
    public static final FaceInfo DOWN = new FaceInfo(
            Direction.DOWN,
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MIN_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MIN_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MIN_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MIN_Y, VertexCorner.MAX_Z)
    );

    /** North cube face. */
    public static final FaceInfo NORTH = new FaceInfo(
            Direction.NORTH, 
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MAX_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MIN_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MIN_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MAX_Y, VertexCorner.MIN_Z)
    );

    /** South cube face. */
    public static final FaceInfo SOUTH = new FaceInfo(
            Direction.SOUTH,
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MAX_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MIN_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MIN_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MAX_Y, VertexCorner.MAX_Z)
    );


    /** West cube face. */
    public static final FaceInfo WEST = new FaceInfo(
            Direction.WEST,
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MAX_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MIN_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MIN_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MIN_X, VertexCorner.MAX_Y, VertexCorner.MAX_Z)
    );

    /** East cube face. */
    public static final FaceInfo EAST = new FaceInfo(
            Direction.EAST,
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MAX_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MIN_Y, VertexCorner.MAX_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MIN_Y, VertexCorner.MIN_Z),
            new VertexInfo(VertexCorner.MAX_X, VertexCorner.MAX_Y, VertexCorner.MIN_Z)
    );

    /**
     * Returns the predefined face for a direction.
     *
     * @param facing cube face direction
     * @return face information for the direction
     */
    public static FaceInfo fromFacing(Direction facing) {
        return switch (facing) {
            case UP -> UP;
            case DOWN -> DOWN;
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
        };
    }

    /**
     * Creates face information with four ordered corners.
     *
     * @param direction cube face direction
     * @param corner1 first face corner
     * @param corner2 second face corner
     * @param corner3 third face corner
     * @param corner4 fourth face corner
     */
    public FaceInfo(Direction direction,
                    VertexInfo corner1, 
                    VertexInfo corner2, 
                    VertexInfo corner3, 
                    VertexInfo corner4) {
        this.direction = direction;
        corners = new VertexInfo[] {
                corner1, 
                corner2, 
                corner3, 
                corner4
        };
    }

    /**
     * Returns the UV corner corresponding to a vertex corner.
     *
     * @param info vertex corner information
     * @return matching UV corner
     */
    public UVCorner getCorner(VertexInfo info) {
        for (int i = 0; i < corners.length; i++) {
            if (corners[i].equals(info)) {
                for (UVCorner corner : UVCorner.values()) {
                    if (corner.getIndex() == i) {
                        return corner;
                    }
                }
            }
        }
        throw new IllegalArgumentException("VertexInfo not found in corners");
    }

    /**
     * Returns a vertex corner by its ordered index.
     *
     * @param index corner index from zero through three
     * @return vertex corner information
     */
    public VertexInfo getCorner(int index) {
        return corners[index];
    }
    
    /**
     * Identifies one cuboid corner by its axis-side selections.
     *
     * @param x X-axis corner selection
     * @param y Y-axis corner selection
     * @param z Z-axis corner selection
     */
    public static record VertexInfo(VertexCorner x, VertexCorner y, VertexCorner z) {
        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof VertexInfo(VertexCorner x1, VertexCorner y1, VertexCorner z1))) return false;
            return this.x == x1 && this.y == y1 && this.z == z1;
        }
    }
}
