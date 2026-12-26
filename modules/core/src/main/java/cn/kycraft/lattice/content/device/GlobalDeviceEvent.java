package cn.kycraft.lattice.content.device;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Describes a completed change to the global device store. Published synchronously on
 * the manager's event bus; the device and optional merge source are object references,
 * not serialized snapshots.
 */
public final class GlobalDeviceEvent extends Event {
    /** Identifies which global-device operation posted an event. */
    public enum Action {
        /** A saved device was reconstructed; the manager's startup attribute index is ready. */
        LOAD,
        /** A new device was assigned its UUID and added to the live store. */
        CREATE,
        /** The live device was marked dirty for its next payload save. */
        CHANGE,
        /** The device was removed from the live store; its former instance remains in the event. */
        REMOVE,
        /** The surviving device accepted the other device and the source has been removed. */
        MERGE,
        /** The attribute was added and the corresponding index was updated. */
        ATTRIBUTE_ADD,
        /** The attribute was removed and its index entry was updated. */
        ATTRIBUTE_REMOVE
    }

    /**
     * Identifies the device consumed by a merge.
     *
     * @param id former global ID of the source
     * @param device source instance retained in the event after removal
     */
    public record Source(UUID id, Device device) {}

    private final MinecraftServer server;
    private final Action action;
    private final UUID id;
    private final Device device;
    private final @Nullable Source source;
    private final @Nullable DeviceAttribute attribute;

    GlobalDeviceEvent(MinecraftServer server, Action action, UUID id, Device device,
                      @Nullable Source source, @Nullable DeviceAttribute attribute) {
        this.server = server;
        this.action = action;
        this.id = id;
        this.device = device;
        this.source = source;
        this.attribute = attribute;
    }

    /**
     * Returns the server to whose device store this event belongs.
     *
     * @return server active at the time of publication
     */
    public MinecraftServer server() { return server; }
    /**
     * Identifies the change already applied to the store.
     *
     * @return event action
     */
    public Action action() { return action; }
    /**
     * Identifies the device acted upon; a merge uses the surviving target's ID.
     *
     * @return affected global device ID
     */
    public UUID id() { return id; }
    /**
     * Returns the affected live object, or the former object for a remove event.
     *
     * @return device instance carried by this publication
     */
    public Device device() { return device; }
    /**
     * Identifies the consumed device for a merge.
     *
     * @return source ID and instance on {@link Action#MERGE}, otherwise null
     */
    public @Nullable Source source() { return source; }
    /**
     * Returns the attribute involved in an attribute change.
     *
     * @return added or removed attribute for the corresponding action, otherwise null
     */
    public @Nullable DeviceAttribute attribute() { return attribute; }
}
