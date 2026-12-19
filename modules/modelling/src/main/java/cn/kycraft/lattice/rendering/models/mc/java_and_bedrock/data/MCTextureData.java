package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data;

import cn.kycraft.lattice.rendering.models.mc.source.texture.LatticeTextureManager;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** Connects model texture data to the sprite published by its client texture manager. */
public class MCTextureData implements TextureData, SpriteHolder {

    @NonNull
    @Getter
    private final Object identifier;

    @NonNull
    @Getter
    private final LatticeTextureManager textureManager;

    @Setter
    private boolean dividedByTextureSize;

    /**
     * Creates a sprite reference with texture-size UV division disabled.
     *
     * @param identifier key used when registering the sprite with the texture manager
     * @param textureManager manager that resolves the sprite key
     */
    public MCTextureData(@NonNull Object identifier, @NonNull LatticeTextureManager textureManager) {
        this(identifier, textureManager, false);
    }

    /**
     * Creates a sprite reference with an explicit texture-size UV division flag.
     *
     * @param identifier key used when registering the sprite with the texture manager
     * @param textureManager manager that resolves the sprite key
     * @param dividedByTextureSize value exposed to consumers by {@link #shouldDividedByTextureSize()}
     */
    public MCTextureData(@NonNull Object identifier, @NonNull LatticeTextureManager textureManager, boolean dividedByTextureSize) {
        this.identifier = identifier;
        this.textureManager = textureManager;
        this.dividedByTextureSize = dividedByTextureSize;
    }

    /**
     * Looks up the sprite in the texture manager's currently published sprites.
     *
     * @return the loaded sprite, or {@code null} if the key has no loaded sprite
     */
    public TextureAtlasSprite getSprite() {
        return textureManager.get(identifier);
    }

    /**
     * Reports the current texture-size UV division flag.
     *
     * @return the flag supplied at construction or updated through the setter
     */
    @Override
    public boolean shouldDividedByTextureSize() {
        return dividedByTextureSize;
    }
}
