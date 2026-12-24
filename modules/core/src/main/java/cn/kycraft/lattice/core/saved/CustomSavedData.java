package cn.kycraft.lattice.core.saved;

import net.minecraft.core.HolderLookup;

import java.nio.file.Path;

/**
 * Base class for server data managed by {@link CustomSavedDataManager}. Subclasses
 * supply persistence by overriding {@link #save(Path, HolderLookup.Provider)}.
 */
public class CustomSavedData {
    /**
     * Creates an entry ready for a subclass to initialize.
     */
    public CustomSavedData() {}
    /**
     * Writes the data for the current server save. The base implementation performs no writes.
     * @param path world save root directory
     * @param provider server registry lookup for data encoding
     */
    public void save(Path path, HolderLookup.Provider provider) {}
}
