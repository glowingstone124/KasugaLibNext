package cn.kycraft.lattice.registration.data_driven.handler;

import cn.kycraft.lattice.registration.data_driven.TypeHandler;

/**
 * Base type for handlers that store parsed definitions as build metadata instead of registry entries.
 *
 * @param <T> parsed definition type
 */
public abstract class MetaTypeHandler<T> implements TypeHandler<T> {

    /** Creates a metadata-only handler. */
    protected MetaTypeHandler() {}
}
