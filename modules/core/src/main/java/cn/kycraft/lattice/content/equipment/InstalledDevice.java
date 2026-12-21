package cn.kycraft.lattice.content.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/** One physical unit. World hosts and moving carriers must hand off ownership before ticking it. */
public interface InstalledDevice extends AutoCloseable {
    enum Lamp {
        OFF,
        READY,
        ACTIVE,
        FAULT
    }

    record Status(Lamp lamp, String message, long activityTick) {
        public static Status offline() {
            return new Status(Lamp.OFF, "", Long.MIN_VALUE);
        }
    }

    default Status status() {
        return Status.offline();
    }

    default CompoundTag save() {
        return new CompoundTag();
    }

    default void worldTick(ServerLevel level, BlockPos pos) {}

    default boolean consumePersistenceDirty() {
        return false;
    }

    /** Empty for a read-only panel. The owner validates reach and occupant before invoking. */
    default String selector() {
        return "";
    }

    default void operate(Player player) {}

    default void removed() {
        close();
    }

    @Override
    default void close() {}
}
