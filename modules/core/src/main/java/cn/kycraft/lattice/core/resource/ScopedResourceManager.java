package cn.kycraft.lattice.core.resource;

import cn.kycraft.lattice.core.holder.Holder;
import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.core.resource.pack.ScopedVanillaFileResourcePack;
import cn.kycraft.lattice.core.resource.pack.ScopedVanillaPathResourcePack;
import cn.kycraft.lattice.core.resource.pack.VfsBackedPackResources;
import cn.kycraft.lattice.mixins.*;
import net.minecraft.server.packs.CompositePackResources;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Adapts the supported packs of a Minecraft resource manager for scoped access. Each reload
 * rebuilds the pack lists in encounter order and then notifies the registered listeners.
 */
public class ScopedResourceManager implements ResourceManagerReloadListener {
    private volatile ResourceManager resourceManager;
    private List<ScopedPackResources> packResources = new ArrayList<>();
    private final Set<ScopedPackResources> serverPacks = Collections.newSetFromMap(new IdentityHashMap<>());
    private List<ScopedResourcePackListener> listeners = new ArrayList<>();

    /**
     * Builds the initial scoped pack list by reloading the supplied manager.
     *
     * @param resourceManager Minecraft manager whose current packs are to be adapted
     */
    public ScopedResourceManager(ResourceManager resourceManager) {
        reload(resourceManager);
    }

    /**
     * Replaces the active manager and rebuilds the scoped pack list before invoking listeners
     * synchronously in registration order. Composite packs contribute their primary pack before
     * their stack. Unrecognized pack implementations do not add scoped entries.
     *
     * @param rm Minecraft manager that supplies the new pack set
     */
    public void reload(ResourceManager rm) {
        this.resourceManager = rm;
        packResources.clear();
        serverPacks.clear();
        Iterator<PackResources> vanillaPacks  = rm.listPacks().iterator();
        while(vanillaPacks.hasNext()) {
            adapt(vanillaPacks.next(), false);
        }
        for (ScopedResourcePackListener listener : listeners) {
            listener.onReloaded(this);
        }
    }

    /**
     * The vanilla resource manager this scoped manager wraps.
     *
     * @return the manager most recently supplied to this instance
     */
    public ResourceManager getResourceManager() {
        return resourceManager;
    }

    /**
     * Creates a borrowed view for the given pack type. The view consults this object for the
     * current manager on each operation, so an existing view follows later reloads.
     *
     * @param type pack type whose directory is used when capturing resources
     * @return a new view backed by the current manager supplier
     */
    public cn.kycraft.lattice.core.resource.pack.McManagedResourceView managedView(net.minecraft.server.packs.PackType type) {
        return new cn.kycraft.lattice.core.resource.pack.McManagedResourceView(() -> resourceManager, type);
    }

    /**
     * Rebuilds the scoped view when Minecraft reports a reload.
     *
     * @param rm newly active Minecraft resource manager
     */
    @Override
    public void onResourceManagerReload(@NotNull ResourceManager rm) {
        this.reload(rm);
    }

    private void adapt(PackResources next, boolean inheritedServerSource) {
        boolean serverSource = inheritedServerSource || next.location().source() == PackSource.SERVER;
        if(next instanceof CompositePackResources composite) {
            adapt(((CompositePackResourcesAccess) composite).getPrimaryPackResources(), serverSource);
            for (PackResources resources : ((CompositePackResourcesAccess) composite).getPackResourcesStack()) {
                adapt(resources, serverSource);
            }
        } else if(next instanceof VfsBackedPackResources vfsBacked) {
            add(vfsBacked.asScopedPackResources(), serverSource);
        } else if(next instanceof PathPackResources path) {
            add(new ScopedVanillaPathResourcePack(((PathPackResourcesMixin) path).getRoot(), path), serverSource);
        } else if(next instanceof FilePackResources file) {
            add(new ScopedVanillaFileResourcePack(((SharedZipFileAccessAccess)((FilePackResourcesMixin)file).getZipFileAccess()).invokeGetOrCreateZipFile()), serverSource);
        }
    }

    private void add(ScopedPackResources resources, boolean serverSource) {
        packResources.add(resources);
        if (serverSource) serverPacks.add(resources);
    }

    /**
     * Packs supplied by the connected multiplayer server for this reload.
     * The returned set is an unmodifiable snapshot of membership, not a live view.
     *
     * @return server-supplied scoped packs from the current reload
     */
    public Set<ScopedPackResources> getServerSuppliedPacks() {
        return Set.copyOf(serverPacks);
    }

    /**
     * Returns the backing list of adapted packs, not a snapshot. Reload clears and repopulates
     * the same list; copy it when a reload-independent list of references is needed.
     *
     * @return the live list in adaptation order
     */
    public List<ScopedPackResources> getPackResources() {
        return packResources;
    }

    /**
     * Appends a listener and immediately calls it with this manager. It is called again after
     * subsequent reloads; registering the same listener twice adds two registrations.
     *
     * @param listener listener to register and call
     */
    public void addListener(ScopedResourcePackListener listener) {
        listeners.add(listener);
        listener.onReloaded(this);
    }
}
