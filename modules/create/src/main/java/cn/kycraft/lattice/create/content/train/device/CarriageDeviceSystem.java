package cn.kycraft.lattice.create.content.train.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/**
 * One instance per physical carriage. A changed route is not a device removal.
 * <p>Hooks for a system retained by a physical carriage store; loss of its current route is not
 * removal of its persistent state.
 */
public interface CarriageDeviceSystem {
    /**
     * Discovers local mounts and opens their ports. The carriage manager runs all scans for this car
     * before calling its input-update hooks.
     *
     * @param level level for this acquisition pass
     */
    default void scan(Level level) {}

    /**
     * Publishes this car's sampled inputs after its scan phase.
     *
     * @param level level for this acquisition pass
     */
    default void updateInputs(Level level) {}

    /**
     * Consumes delivered readings and updates local monitor outputs before circuit resolution.
     *
     * @param level level for this monitoring pass
     */
    default void updateMonitors(Level level) {}

    /**
     * Samples local actuation demand; the train visits all cars in this phase before starting
     * exchanges.
     *
     * @param tick control tick shared by the actuation phases
     */
    default void prepareActuation(long tick) {}

    /**
     * Reads neighbours' prepared levels and accumulates this car's pending changes before any car
     * commits.
     *
     * @param tick control tick shared by the actuation phases
     */
    default void exchange(long tick) {}

    /**
     * Commits local feedback; this carriage's information bus is dispatched after its systems complete
     * this phase.
     *
     * @param tick control tick shared by the actuation phases
     */
    default void actuate(long tick) {}

    /**
     * Receives this carriage manager's regular update; duplicate updates for its last level game time
     * are suppressed.
     *
     * @param level level used for this update
     */
    default void tick(Level level) {}

    /**
     * Release live subscriptions without writing to a removed or unloaded contraption.
     * <p>Releases live route subscriptions when the carriage manager detaches; do not write through a
     * vanished contraption.
     */
    default void suspended() {}

    /** Refreshes route-dependent state after binding to a new train, physical mirror or index. */
    default void rerouted() {}

    /**
     * Receives the disassembly values forwarded by the train manager; this is distinct from temporary
     * suspension.
     *
     * @param direction assembly direction from the caller
     * @param position disassembly position from the caller
     */
    default void notifyDisassemble(Direction direction, BlockPos position) {}

    /**
     * Restores this newly installed system before it enters the manager's active list.
     *
     * @param data saved compound for this descriptor's key
     */
    default void loadCarriage(CompoundTag data) {}

    /**
     * Writes this system's persistent fields when the physical store requests them.
     *
     * @param data fresh compound to fill for this descriptor's key
     */
    default void saveCarriage(CompoundTag data) {}
}
