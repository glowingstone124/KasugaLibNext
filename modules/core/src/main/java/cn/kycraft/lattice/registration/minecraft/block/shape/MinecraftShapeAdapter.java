package cn.kycraft.lattice.registration.minecraft.block.shape;

import cn.kycraft.lattice.geometry.Box;
import cn.kycraft.lattice.geometry.Shape;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Objects;

/**
 * Converts host-neutral block-local axis-aligned boxes into Minecraft voxel shapes.
 */
public final class MinecraftShapeAdapter {
    private MinecraftShapeAdapter() {
    }

    /**
     * Unions the boxes at their existing block-local coordinates and optimizes the result once at the end. An empty input yields Minecraft's empty shape.
     *
     * @param shape geometry in block units
     * @return voxel shape representing the union
     * @throws NullPointerException if the shape is null
     * @throws IllegalArgumentException if Minecraft discretizes a supplied fragment to an empty shape
     */
    public static VoxelShape toVoxelShape(Shape shape) {
        Objects.requireNonNull(shape, "shape");
        if (shape.isEmpty()) return Shapes.empty();

        VoxelShape result = Shapes.empty();
        for (Box box : shape.boxes()) {
            VoxelShape part = Shapes.create(
                    box.minX(),
                    box.minY(),
                    box.minZ(),
                    box.maxX(),
                    box.maxY(),
                    box.maxZ()
            );
            if (part.isEmpty()) {
                throw new IllegalArgumentException(
                        "Minecraft cannot represent shape fragment " + box
                                + " at its 1e-7 host precision");
            }
            result = Shapes.joinUnoptimized(result, part, BooleanOp.OR);
        }
        return result.optimize();
    }
}
