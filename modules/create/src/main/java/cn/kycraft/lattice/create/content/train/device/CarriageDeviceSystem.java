package cn.kycraft.lattice.create.content.train.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/** One instance per physical carriage. A changed route is not a device removal. */
public interface CarriageDeviceSystem {
    /** Discover mounts and establish device ports before any system publishes readings. */
    default void scan(Level level) {}

    default void updateInputs(Level level) {}

    default void updateMonitors(Level level) {}

    /** Sample local circuit demands. Do not inspect a neighbour until all cars have sampled. */
    default void prepareActuation(long tick) {}

    /** Read the neighbours' frozen levels and accumulate only this car's changes. */
    default void exchange(long tick) {}

    /** Commit local feedback before any backend integrates forces. */
    default void actuate(long tick) {}

    default void tick(Level level) {}

    /** Release live subscriptions without writing to a removed or unloaded contraption. */
    default void suspended() {}

    default void rerouted() {}

    default void notifyDisassemble(Direction direction, BlockPos position) {}

    default void loadCarriage(CompoundTag data) {}

    default void saveCarriage(CompoundTag data) {}
}
