package cn.kycraft.lattice.create.content.train.device;

import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Binds the namespaced IDs stored in train NBT to the types that create device systems.
 * Register each type during setup, before constructing managers or restoring saved trains.
 * Use the registration methods to keep the ID, both lookup maps, and context membership in sync.
 */
public class TrainDeviceRegistry {
    /**
     * Live index used to resolve a saved device ID to its registered type.
     */
    public static final HashMap<ResourceLocation, TrainDeviceSystemType<?>> REGISTRY = new HashMap<>();
    /**
     * Live index from each registered type to the ID assigned at registration.
     */
    public static final HashMap<TrainDeviceSystemType<?>, ResourceLocation> REVERSE_REGISTRY = new HashMap<>();

    /**
     * Live set of types created for every new manager. During restore, a manager also fills in
     * context types missing from the save; it preserves an unreadable entry instead of replacing it.
     */
    public static final Set<TrainDeviceSystemType<?>> CONTEXT = new HashSet<>();

    /**
     * Registers a device type for lookup and explicit installation, leaving it out of {@link #CONTEXT}.
     *
     * @param location persistent namespaced ID used in train saves
     * @param type device type to bind to this ID
     * @throws NullPointerException if either argument is null
     * @throws IllegalArgumentException if the ID or type is already registered
     * @throws IllegalStateException if the unregistered type already carries a different ID
     */
    public static void register(ResourceLocation location, TrainDeviceSystemType<?> type) {
        register(location, type, false);
    }

    /**
     * Binds a type to its persistent ID in both lookup maps and optionally adds it to {@link #CONTEXT}.
     * A type constructed with an explicit ID must carry the same ID used here.
     *
     * @param location persistent namespaced ID used in train saves
     * @param type device type to bind to this ID
     * @param contextDevice true to create this type automatically when a train device manager is constructed
     * @throws NullPointerException if the ID or type is null
     * @throws IllegalArgumentException if the ID or type is already registered, including the same pair
     * @throws IllegalStateException if the unregistered type already carries a different ID
     */
    public static void register(ResourceLocation location, TrainDeviceSystemType<?> type, boolean contextDevice) {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(type, "type");
        if (REGISTRY.containsKey(location)) {
            throw new IllegalArgumentException("Duplicate registration for " + location);
        }
        if (REVERSE_REGISTRY.containsKey(type)) {
            throw new IllegalArgumentException("Duplicate registration for " + type);
        }
        // 绑定稳定 id：类型对象自带 id 时，后续 write 不再依赖对象身份反查。
        type.assignId(location);
        REGISTRY.put(location, type);
        REVERSE_REGISTRY.put(type, location);
        if(contextDevice) {
            CONTEXT.add(type);
        }
    }

    /**
     * Calls each current context type's factory once with the supplied manager and collects its
     * result. Each call builds a new map; changing that map leaves context membership unchanged.
     *
     * @param manager owner passed to each device factory
     * @return mutable map from each context type to its factory result
     */
    public static Map<TrainDeviceSystemType<?>, TrainDeviceSystem> createInitialContextDevices(TrainDeviceManager manager) {
        Map<TrainDeviceSystemType<?>,TrainDeviceSystem> devices = new HashMap<>();
        for(TrainDeviceSystemType<?> type : CONTEXT) {
            devices.put(type, type.create(manager));
        }
        return devices;
    }

    /**
     * Looks up the device type to use when restoring a saved ID.
     *
     * @param id namespaced device ID
     * @return the registered type, or {@code null} if the ID has no registration
     */
    @Nullable
    public static TrainDeviceSystemType<?> get(ResourceLocation id) {
        return REGISTRY.get(id);
    }

    /**
     * Returns the registered ID, falling back to the type's own stable ID. A type constructed
     * with an explicit ID can supply it before registration; use {@link #get(ResourceLocation)}
     * to resolve that ID to the registered type.
     *
     * @param type device type to look up, or {@code null}
     * @return its registered or preassigned ID, or {@code null} if the type or both IDs are absent
     */
    @Nullable
    public static ResourceLocation getKey(TrainDeviceSystemType<?> type) {
        if (type == null) {
            return null;
        }
        ResourceLocation id = REVERSE_REGISTRY.get(type);
        return id != null ? id : type.id();
    }
}
