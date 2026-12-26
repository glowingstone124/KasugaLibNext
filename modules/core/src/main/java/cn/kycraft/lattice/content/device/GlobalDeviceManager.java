package cn.kycraft.lattice.content.device;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.core.saved.CustomSavedDataManager;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * Manages world-scoped devices by UUID across the server's dimensions. Startup rebuilds
 * the live device map and attribute indexes from saved records. Use device operations on
 * the server thread; they update the store and post {@link GlobalDeviceEvent} on the
 * calling thread. Attribute edits and device-payload edits use distinct dirty markers.
 */
@Context()
public class GlobalDeviceManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final IEventBus eventBus;
    HashMap<UUID, Device> devices = new HashMap<>();
    GlobalDeviceSavedData.Customized manager;
    private MinecraftServer server;

    @Inject() CustomSavedDataManager dataManager;

    AttributeIndex index = new AttributeIndex();

    /**
     * Registers the device store's server-started and server-stopped listeners.
     *
     * @param eventBus game bus used for server lifecycle and global-device events
     */
    public GlobalDeviceManager(@Named("forgeEventBus")IEventBus eventBus) {
        this.eventBus = eventBus;
        eventBus.addListener(this::onServerStarted);
        eventBus.addListener(this::onServerStopped);
    }
    /**
     * Opens the scoped store, recreates devices from readable UUID-named records and builds
     * the attribute indexes. Load events are posted after the indexes and device map are ready.
     *
     * @param event lifecycle event identifying the server whose device store will be opened
     */
    public void onServerStarted(ServerStartedEvent event) {
        devices.clear();
        server = event.getServer();
        manager = dataManager.get(
                GlobalDeviceSavedData.Customized.class,
                (p,r,f)->new GlobalDeviceSavedData.Customized(this, p, r, f)
        );
        HashMap<UUID, GlobalDeviceSavedData> allSavedData = new HashMap<>();
        for (String savedName : manager.getAllSavedNames()) {
            try {
                UUID id = UUID.fromString(savedName);
                GlobalDeviceSavedData data = manager.get(savedName);
                if (data == null) continue;
                Device device = data.create();
                if (device == null) {
                    LOGGER.warn("Global device {} has no registered type", id);
                    continue;
                }
                devices.put(id, device);
                allSavedData.put(id, data);
            } catch (RuntimeException failure) {
                LOGGER.error("Could not load global device {}", savedName, failure);
            }
        }
        index.reindex(allSavedData);
        for (Map.Entry<UUID, Device> entry : Map.copyOf(devices).entrySet()) {
            publish(GlobalDeviceEvent.Action.LOAD, entry.getKey(), entry.getValue(), null, null);
        }
    }

    /**
     * Clears the live devices and indexes and releases the active server and store.
     * Persistence is handled during the saved-data save and server-stopping phases.
     *
     * @param event stopped-server lifecycle notification
     */
    public void onServerStopped(ServerStoppedEvent event) {
        devices.clear();
        index.clear();
        manager = null;
        server = null;
    }

    /**
     * Serializes each dirty live device into its scoped saved-data record, marks that
     * record dirty and clears the device's dirty flag. The enclosing saved-data save writes
     * the records to disk.
     */
    public void saveToData() {
        for (Map.Entry<UUID, Device> idDeviceEntry : this.devices.entrySet()) {
            Device device = idDeviceEntry.getValue();
            if (!device.isDirty()) continue;
            GlobalDeviceSavedData savedData = manager.computeIfAbsent(idDeviceEntry.getKey().toString());
            savedData.load(device);
            savedData.setDirty();
            device.cleanDirty();
        }
    }

    /**
     * Adds an attribute to a live device, updates its index and marks the record dirty
     * before posting an attribute-add event. Repeating an equal attribute is a no-op.
     *
     * @param deviceId device to update; unknown IDs are ignored
     * @param attribute attribute to attach
     */
    public void addAttribute(UUID deviceId, DeviceAttribute attribute) {
        if(!this.devices.containsKey(deviceId))
            return;
        GlobalDeviceSavedData savedData = manager.computeIfAbsent(deviceId.toString());
        if (savedData.attributes.contains(attribute)) return;
        index.notifyAttributeAdded(deviceId, attribute);
        savedData.attributes.add(attribute);
        savedData.setDirty();
        publish(GlobalDeviceEvent.Action.ATTRIBUTE_ADD, deviceId, devices.get(deviceId), null, attribute);
    }

    /**
     * Removes a matching attribute from the stored list and its index, marks the record
     * dirty and posts an attribute-remove event. A missing device or attribute is ignored.
     *
     * @param deviceId device to update
     * @param attribute attribute to remove
     */
    public void removeAttribute(UUID deviceId, DeviceAttribute attribute) {
        if(!this.devices.containsKey(deviceId))
            return;
        GlobalDeviceSavedData savedData = manager.computeIfAbsent(deviceId.toString());
        if (!savedData.attributes.remove(attribute)) return;
        index.notifyAttributeRemoved(deviceId, attribute);
        savedData.setDirty();
        publish(GlobalDeviceEvent.Action.ATTRIBUTE_REMOVE, deviceId, devices.get(deviceId), null, attribute);
    }

    /**
     * Reads a live device's stored attribute list. Use {@link #addAttribute(UUID, DeviceAttribute)}
     * and {@link #removeAttribute(UUID, DeviceAttribute)} for edits so the index, dirty state
     * and events follow the change.
     *
     * @param deviceId device to inspect
     * @return the backing list for a live device, or an immutable empty list for an unknown ID
     */
    public List<DeviceAttribute> getAttributes(UUID deviceId) {
        if(!this.devices.containsKey(deviceId))
            return List.of();
        return manager.computeIfAbsent(deviceId.toString()).attributes;
    }

    /**
     * Removes a device from the live map and attribute indexes, schedules removal of its
     * saved record and then posts a remove event carrying the former device. An unknown ID
     * has no effect.
     *
     * @param deviceId device to remove
     */
    public void remove(UUID deviceId) {
        Device device = devices.get(deviceId);
        if (device == null) return;
        for (DeviceAttribute attribute : getAttributes(deviceId)) {
            index.notifyAttributeRemoved(deviceId, attribute);
        }
        this.devices.remove(deviceId);
        manager.remove(deviceId.toString());
        publish(GlobalDeviceEvent.Action.REMOVE, deviceId, device, null, null);
    }

    /**
     * Creates a device of the supplied registered type, captures its initial payload under
     * a fresh UUID and posts a create event. Supply a type registered under its own ID so a
     * subsequent load can resolve it. A device factory must return an instance reporting
     * that exact type.
     *
     * @param type registered device factory and persistence identity
     * @return new world-scoped device ID
     * @throws IllegalStateException if the store is not loaded or the factory returns null
     *         or an instance reporting a different type
     */
    public UUID createDevice(DeviceType<?> type) {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        if (DeviceRegistries.DEVICE.getKey(type) == null) throw new IllegalArgumentException("Device type is not registered");
        Device device = type.create();
        if (device == null || device.getType() != type) throw new IllegalStateException("Device factory returned an invalid device");
        UUID id;
        do { id = UUID.randomUUID(); }
        while (devices.containsKey(id) || manager.get(id.toString()) != null);
        GlobalDeviceSavedData data = manager.computeIfAbsent(id.toString());
        data.load(device);
        data.setDirty();
        devices.put(id, device);
        device.cleanDirty();
        publish(GlobalDeviceEvent.Action.CREATE, id, device, null, null);
        return id;
    }

    /**
     * Marks the current instance for payload serialization and posts a change event. Use
     * this after editing a live device whose own update does not already arrange persistence.
     *
     * @param id changed device; an unknown ID is ignored
     */
    public void markChanged(UUID id) {
        Device device = devices.get(id);
        if (device == null) return;
        device.setDirty();
        publish(GlobalDeviceEvent.Action.CHANGE, id, device, null, null);
    }

    /**
     * Looks up the live device object without creating a record.
     *
     * @param id world-scoped device ID
     * @return the managed instance, or null when the ID is unknown
     * @throws IllegalStateException if the store is not loaded
     */
    public @Nullable Device getDevice(UUID id) {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        return devices.get(id);
    }

    /**
     * Takes an unmodifiable snapshot of the live device IDs.
     *
     * @return IDs currently loaded in the store, in unspecified order
     * @throws IllegalStateException if the store is not loaded
     */
    public List<UUID> getDeviceIds() {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        return List.copyOf(devices.keySet());
    }

    /**
     * Looks up an attribute through the current index. Unique attributes yield at most
     * one owner; indexable attributes can yield multiple owners. Other attribute types have
     * no indexed matches.
     *
     * @param attribute attribute value to find
     * @return unmodifiable snapshot of matching device IDs
     * @throws IllegalStateException if the store is not loaded
     */
    public List<UUID> queryAttribute(DeviceAttribute attribute) {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        return index.queryAttribute(attribute);
    }

    /**
     * Asks the destination's {@link Device#acceptMerge(Device)} hook to consume the
     * source, copies attributes missing at the destination, then removes the source. Listeners
     * observe the source's remove event before the destination's merge event. A hook that
     * changes the destination payload can call {@link Device#setDirty()} to include that
     * change in its next save. Equal IDs and missing devices leave the store unchanged.
     *
     * @param target surviving device ID
     * @param from device whose payload and attributes are presented to the target
     */
    public void merge(UUID target, UUID from) {
        if (target.equals(from)) return;
        Device targetDevice = this.devices.get(target);
        Device fromDevice = this.devices.get(from);
        if (targetDevice == null || fromDevice == null) return;
        List<DeviceAttribute> attributes = List.copyOf(getAttributes(from));
        targetDevice.acceptMerge(fromDevice);
        GlobalDeviceSavedData destination = manager.computeIfAbsent(target.toString());
        for (DeviceAttribute attribute : attributes) {
            if (destination.attributes.contains(attribute)) continue;
            index.notifyAttributeAdded(target, attribute);
            destination.attributes.add(attribute);
            destination.setDirty();
        }
        remove(from);
        publish(GlobalDeviceEvent.Action.MERGE, target, targetDevice, new GlobalDeviceEvent.Source(from, fromDevice), null);
    }

    private void publish(GlobalDeviceEvent.Action action, UUID id, Device device,
                         @Nullable GlobalDeviceEvent.Source source, @Nullable DeviceAttribute attribute) {
        eventBus.post(new GlobalDeviceEvent(server, action, id, device, source, attribute));
    }
}
