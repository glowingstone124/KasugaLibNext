package cn.kycraft.lattice.content.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/** One physical unit. World hosts and moving carriers must hand off ownership before ticking it. */
public interface InstalledDevice extends AutoCloseable {
    /**
     * Panel indicator reported by a running device.
     */
    enum Lamp {
        /**
         * Display the inactive indicator.
         */
        OFF,
        /**
         * Display the ready indicator.
         */
        READY,
        /**
         * Display the activity indicator.
         */
        ACTIVE,
        /**
         * Display the fault indicator.
         */
        FAULT
    }

    /**
     * Snapshot for a host's status display.
     *
     * @param lamp indicator to display
     * @param message device-provided status text
     * @param activityTick activity timestamp reported by the device
     */
    record Status(Lamp lamp, String message, long activityTick) {
        /**
         * Creates an off status with empty text and {@link Long#MIN_VALUE} as its activity tick.
         *
         * @return the offline status
         */
        public static Status offline() {
            return new Status(Lamp.OFF, "", Long.MIN_VALUE);
        }
    }

    /**
     * Reports the panel state; the default returns the offline status.
     *
     * @return the device's current display snapshot
     */
    default Status status() {
        return Status.offline();
    }

    /**
     * Supplies durable state for the host to carry on the item. The default creates an empty compound.
     *
     * @return the state to store for the next installation
     */
    default CompoundTag save() {
        return new CompoundTag();
    }

    /**
     * Receives a stationary server tick when the device definition opts into world ticking. The default leaves state unchanged.
     *
     * @param level level hosting the device
     * @param pos position of the device container
     */
    default void worldTick(ServerLevel level, BlockPos pos) {}

    /**
     * Lets the host consume a pending persistence change after a tick. The default reports a clean device.
     *
     * @return true when the host should persist an update
     */
    default boolean consumePersistenceDirty() {
        return false;
    }

    /**
     * Empty for a read-only panel. The owner validates reach and occupant before invoking.
     *
     * @return the operation selector, or an empty string for a read-only panel
     */
    default String selector() {
        return "";
    }

    /**
     * Handles an operation after the owner validates the player. The default performs no action.
     *
     * @param player validated player operating the unit
     */
    default void operate(Player player) {}

    /**
     * Handles removal from the mount. The default delegates to {@link #close()}.
     */
    default void removed() {
        close();
    }

    /**
     * Releases resources held by this runtime. The default has no resources to release.
     */
    @Override
    default void close() {}
}
