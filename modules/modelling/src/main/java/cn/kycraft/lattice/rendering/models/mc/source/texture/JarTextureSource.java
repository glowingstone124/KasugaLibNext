package cn.kycraft.lattice.rendering.models.mc.source.texture;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * Resolves texture IDs against Minecraft's active client resource packs.
 */
public class JarTextureSource extends TextureSource<ResourceLocation> {


    /**
     * Creates a source backed by Minecraft resources.
     *
     * @param name source name used when registering this loader
     */
    public JarTextureSource(String name) {
        super(name);
    }

    /**
     * Uses the logical texture ID as the sprite name.
     *
     * @param sourceIdentifier texture ID without the textures prefix or PNG suffix
     * @return the same logical texture ID
     */
    @Override
    public ResourceLocation toRL(ResourceLocation sourceIdentifier) {
        return sourceIdentifier;
    }

    /**
     * Resolves and opens the texture in the active client resource manager.
     *
     * @param input texture ID; its path is resolved as {@code textures/<path>.png} in its namespace
     * @return an open stream the caller must close, or an empty optional if the resource
     *         is missing or cannot be opened
     */
    @Override
    public Optional<InputStream> getInput(ResourceLocation input) {
        ResourceLocation location = ResourceLocation.tryBuild(input.getNamespace(), "textures/" + input.getPath() + ".png");
        ResourceManager manager = Minecraft.getInstance().getResourceManager();
        Optional<Resource> resource = manager.getResource(location);
        if (resource.isEmpty()) return Optional.empty();
        try {
            return Optional.of(resource.get().open());
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    @Override
    public Class<ResourceLocation> getInputType() {
        return ResourceLocation.class;
    }

    @Override
    public boolean isValidInput(Object input) {
        return input instanceof ResourceLocation;
    }
}
