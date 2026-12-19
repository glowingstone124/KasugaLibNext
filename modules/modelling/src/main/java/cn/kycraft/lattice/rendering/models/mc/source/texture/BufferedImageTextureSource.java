package cn.kycraft.lattice.rendering.models.mc.source.texture;

import cn.kycraft.lattice.structure.Pair;
import net.minecraft.resources.ResourceLocation;

import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Locale;
import java.util.Optional;

/**
 * Loads in-memory images addressed by pairs of a sprite key and a {@link BufferedImage}.
 */
public class BufferedImageTextureSource extends TextureSource<Pair> {

    /**
     * Creates a source for in-memory images.
     *
     * @param name source name used when registering this loader
     */
    public BufferedImageTextureSource(String name) {
        super(name);
    }

    /**
     * Derives the sprite name from the first value of the pair. A resource location is
     * used directly; a string is lowercased and interpreted in the lattice namespace.
     *
     * @param sourceIdentifier pair with a non-null key and an image
     * @return the supplied or derived name, falling back to a key-hash name
     */
    @Override
    public ResourceLocation toRL(Pair sourceIdentifier) {
        if (sourceIdentifier.getFirst() instanceof ResourceLocation rl) {
            return rl;
        } else if (sourceIdentifier.getFirst() instanceof String str) {
            ResourceLocation rl = ResourceLocation.tryBuild("lattice", str.toLowerCase(Locale.ROOT));
            if (rl != null) return rl;
        }
        return ResourceLocation.tryBuild("lattice", "textures/" + sourceIdentifier.getFirst().hashCode());
    }

    /**
     * Encodes the image to an in-memory PNG stream.
     *
     * @param input pair whose second value is the source image
     * @return an open stream the caller must close, or an empty optional if encoding
     *         reports an I/O error
     */
    @Override
    public Optional<InputStream> getInput(Pair input) {
        try(ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            ImageIO.write((BufferedImage) input.getSecond(), "png", baos);
            byte[] bytes = baos.toByteArray();
            ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
            return Optional.of(bais);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    @Override
    public Class<Pair> getInputType() {
        return Pair.class;
    }

    @Override
    public boolean isValidInput(Object input) {
        if (!(input instanceof Pair<?,?> pair)) return false;
        return pair.getSecond() instanceof BufferedImage;
    }
}
