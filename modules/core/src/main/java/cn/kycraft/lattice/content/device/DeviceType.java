package cn.kycraft.lattice.content.device;

import java.util.function.Supplier;

/**
 * Supplies devices of one type. Constructing the type does not register it or
 * create a device. For a device that must survive a global-store reload, register
 * this type and have its devices report this same instance from {@link Device#getType()}.
 *
 * @param <T> device supplied by this type
 */
public class DeviceType<T extends Device> {
    private Supplier<T> factory;
    /**
     * Stores the factory for later calls to {@link #create()} without invoking it.
     *
     * @param factory supplier to call whenever a device is requested
     */
    public DeviceType(Supplier<T> factory) {
        this.factory = factory;
    }
    /**
     * Invokes the stored supplier once and returns its result without caching or
     * validating it. The supplier determines whether calls return distinct instances.
     *
     * @return the supplier's result, unchanged
     * @throws NullPointerException if this type was constructed with a null supplier
     */
    public T create() {
        return this.factory.get();
    }
}
