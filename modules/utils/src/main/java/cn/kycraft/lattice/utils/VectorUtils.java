package cn.kycraft.lattice.utils;

import net.minecraft.core.BlockPos;

/** Formatting helpers for Minecraft vector values. */
public class VectorUtils {
    /** Creates a vector-formatting helper. */
    public VectorUtils() {}

    /**
     * Formats a block position as {@code x_y_z}.
     *
     * @param localPos block position to format
     * @return underscore-separated coordinates
     */
    public static String blockPosAsUnderlineFormat(BlockPos localPos) {
        return localPos.getX() + "_" + localPos.getY() + "_" + localPos.getZ();
    }
}
