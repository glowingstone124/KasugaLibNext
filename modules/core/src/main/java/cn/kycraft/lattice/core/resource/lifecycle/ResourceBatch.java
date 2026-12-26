package cn.kycraft.lattice.core.resource.lifecycle;

import cn.kycraft.lattice.core.resource.routing.ResourceRouting;
import cn.kycraft.lattice.core.resource.view.ResourceCatalog;
import java.util.List;

/**
 * The catalog and the routes selected for one consumer on this invocation. The route
 * list preserves its supplied order; consumers may be invoked with an empty list.
 *
 * @param catalog shared catalog for the resource generation being prepared
 * @param routes immutable list of the entry point's selected routes
 */
public record ResourceBatch(ResourceCatalog catalog, List<ResourceRouting.Route> routes) {
    /**
     * Copies the selected routes while retaining the supplied catalog.
     *
     * @param catalog shared catalog
     * @param routes selected routes in delivery order
     * @throws NullPointerException if the route list or an entry is null
     */
    public ResourceBatch { routes = List.copyOf(routes); }
}
