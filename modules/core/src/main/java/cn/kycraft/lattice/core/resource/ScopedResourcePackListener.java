package cn.kycraft.lattice.core.resource;

/**
 * Receives the current scoped pack manager immediately on registration and after its
 * pack list has been rebuilt for a reload.
 */
public interface ScopedResourcePackListener {
    /**
     * Inspects the active manager after its scoped list is available. The callback runs
     * synchronously on the thread registering the listener or performing the reload.
     *
     * @param resourceManager manager exposing the current pack list
     */
    public void onReloaded(ScopedResourceManager resourceManager);
}
