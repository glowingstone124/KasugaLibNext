package cn.kycraft.lattice.rendering.models.mc.source.texture;

import net.minecraft.resources.ResourceLocation;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Opens texture input from a regular file on the client filesystem.
 */
public class FileTextureSource extends TextureSource<Path> {

    /**
     * Creates a source for local files.
     *
     * @param name source name used when registering this loader
     */
    public FileTextureSource(String name) {
        super(name);
    }

    /**
     * Computes the atlas sprite name from the path hash.
     *
     * @param sourceIdentifier local file key used to queue the texture
     * @return the derived name in {@code lattice:file_texture/} path prefix
     */
    @Override
    public ResourceLocation toRL(Path sourceIdentifier) {
        return ResourceLocation.tryBuild("lattice",
                "file_texture/file_" + sourceIdentifier.hashCode() + ".png");
    }

    /**
     * Opens the local texture file for reading.
     *
     * @param path path to the image file
     * @return an open stream the caller must close, or an empty optional if the path
     *         is not a regular file or cannot be opened
     */
    @Override
    public Optional<InputStream> getInput(Path path) {
        File file = path.toFile();
        if (!file.exists() || !file.isFile()) return Optional.empty();
        try {
            return Optional.of(file.toURI().toURL().openStream());
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @Override
    public Class<Path> getInputType() {
        return Path.class;
    }

    @Override
    public boolean isValidInput(Object input) {
        return input instanceof Path path && path.toFile().exists() && path.toFile().isFile();
    }
}
