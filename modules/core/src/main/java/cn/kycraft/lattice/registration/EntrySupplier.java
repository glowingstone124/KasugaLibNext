package cn.kycraft.lattice.registration;

/**
 * Provides the value exposed by a registration. The concrete registration type defines
 * its lifecycle and available value.
 *
 * @param <T> value type exposed by this supplier
 */
public interface EntrySupplier<T> {
    /**
     * Obtains this registration's value according to its concrete registration type.
     *
     * @return value exposed by the registration; grouping nodes may return {@code null}
     */
    public T getEntry();
}
