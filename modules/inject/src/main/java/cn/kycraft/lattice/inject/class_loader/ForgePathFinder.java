package cn.kycraft.lattice.inject.class_loader;

import net.neoforged.fml.ModContainer;

import java.nio.file.Path;

/** Resolves resources through a NeoForge mod container. */
public class ForgePathFinder implements IPathFinder {

    private final ModContainer modContainer;

    /**
     * Creates a resolver for one mod container.
     *
     * @param modContainer owning mod container
     */
    public ForgePathFinder(ModContainer modContainer) {
        this.modContainer = modContainer;
    }
    /** Resolves a resource through the mod's owning file. */
    @Override
    public Path find(String path) {
        return modContainer.getModInfo().getOwningFile().getFile().findResource(path);
    }
}
