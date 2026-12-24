package cn.kycraft.lattice.rendering.models.uml.loaders;

import cn.kycraft.lattice.rendering.models.uml.structure.material.Sprite;
import cn.kycraft.lattice.rendering.models.uml.structure.material.SpriteSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteSetData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import lombok.Getter;
import org.joml.Vector2f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds ordered sprite sets for a model loader. Finish individual faces with {@link #endSprite()};
 * {@link #endSpriteSet()} records a frame from the sprites accumulated so far.
 *
 * @param <TextureIdentifier> type of keys used by the parent material builder to look up textures
 */
public class SpriteSetBuilder<TextureIdentifier> {

    private final MaterialSetBuilder<TextureIdentifier> builder;
    private TextureIdentifier textureId;

    private Vector2f uv0, uv1, uv2, uv3;

    private boolean shade;
    private boolean flipU, flipV;
    private boolean ambientOcclusion;
    private boolean culled;
    private boolean emissive;
    private Vector4f color, ambient, specular;

    private SpriteData currentSpriteData;

    private SpriteSetData currentSpriteSetData;

    private final List<Sprite> sprites;

    /**
     * Completed sets in insertion order. The generated accessor exposes the live list.
     */
    @Getter
    private final List<SpriteSet> spriteSets;

    /**
     * Starts an empty sequence with unit-square UVs, white color vectors and all face flags cleared.
     *
     * @param builder material builder supplying textures by identifier
     */
    public SpriteSetBuilder(MaterialSetBuilder<TextureIdentifier> builder) {
        sprites = new ArrayList<>();
        this.builder = builder;
        this.spriteSets = new ArrayList<>();
        clearSprite();
    }

    /**
     * Restores the pending face to its defaults, including its texture ID, data, flags, UVs and color vectors.
     * Previously appended sprites, completed sets and pending set data are retained.
     */
    public void clearSprite() {
        textureId = null;
        flipU = false;
        flipV = false;
        ambientOcclusion = false;
        culled = false;
        emissive = false;
        shade = false;
        uv0 = new Vector2f();
        uv1 = new Vector2f(1, 0);
        uv2 = new Vector2f(1, 1);
        uv3 = new Vector2f(0, 1);
        color = new Vector4f(1, 1, 1, 1);
        ambient = new Vector4f(1, 1, 1, 1);
        specular = new Vector4f(1, 1, 1, 1);
        currentSpriteData = null;
    }

    /**
     * Appends the pending face using the texture currently mapped to its ID, then resets the pending face.
     * The sprite holds the supplied UV and color vectors by reference.
     *
     * @return this builder, ready to describe another face
     */
    public SpriteSetBuilder<TextureIdentifier> endSprite() {
        Sprite sprite = new Sprite(builder.getTexture(textureId), uv0, uv1, uv2, uv3, color, ambient, specular, currentSpriteData);
        sprite.shade = shade;
        sprite.flipU = flipU;
        sprite.flipV = flipV;
        sprite.ambientOcclusion = ambientOcclusion;
        sprite.culled = culled;
        sprite.emissive = emissive;
        sprites.add(sprite);
        clearSprite();
        return this;
    }

    /**
     * Selects the texture lookup key for the pending face. A non-null key also makes {@link #endSpriteSet()} finish the face.
     *
     * @param textureId key in the parent material builder
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> textureId(TextureIdentifier textureId) {
        this.textureId = textureId;
        return this;
    }

    /**
     * Sets the format-specific data passed to the next sprite when it is appended.
     *
     * @param spriteData face data, or {@code null} to leave it unset
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> spriteData(SpriteData spriteData) {
        this.currentSpriteData = spriteData;
        return this;
    }

    /**
     * Sets the format-specific data for the next completed set; finishing an individual face retains it.
     *
     * @param spriteSetData set data, or {@code null} to leave it unset
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> spriteSetData(SpriteSetData spriteSetData) {
        this.currentSpriteSetData = spriteSetData;
        return this;
    }

    /**
     * Sets the top-left UV by reference; its default is {@code (0, 0)}.
     *
     * @param uv0 coordinate for corner 0
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> uv0(Vector2f uv0) {
        this.uv0 = uv0;
        return this;
    }

    /**
     * Sets the top-right UV by reference; its default is {@code (1, 0)}.
     *
     * @param uv1 coordinate for corner 1
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> uv1(Vector2f uv1) {
        this.uv1 = uv1;
        return this;
    }

    /**
     * Sets the bottom-right UV by reference; its default is {@code (1, 1)}.
     *
     * @param uv2 coordinate for corner 2
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> uv2(Vector2f uv2) {
        this.uv2 = uv2;
        return this;
    }

    /**
     * Sets the bottom-left UV by reference; its default is {@code (0, 1)}.
     *
     * @param uv3 coordinate for corner 3
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> uv3(Vector2f uv3) {
        this.uv3 = uv3;
        return this;
    }

    /**
     * Forms an axis-aligned UV rectangle. The two supplied corners are retained; the other two are new vectors
     * computed from the supplied components at the time of this call.
     *
     * @param uv0 first corner, assigned to UV 0
     * @param uv1 opposite corner, assigned to UV 2
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> rectangularUVs(Vector2f uv0, Vector2f uv1) {
        this.uv0 = uv0;
        this.uv1 = new Vector2f(uv1.x, uv0.y);
        this.uv2 = uv1;
        this.uv3 = new Vector2f(uv0.x, uv1.y);
        return this;
    }

    /**
     * Uses three UV corners; the fourth slot shares the third vector so the last edge has zero UV length.
     *
     * @param uv0 first corner
     * @param uv1 second corner
     * @param uv2 third corner, also used for UV 3
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> triangleUVs(Vector2f uv0, Vector2f uv1, Vector2f uv2) {
        this.uv0 = uv0;
        this.uv1 = uv1;
        this.uv2 = uv2;
        this.uv3 = uv2;
        return this;
    }

    /**
     * Sets the face-shading flag copied to the pending sprite at {@link #endSprite()}.
     *
     * @param shade {@code true} to set the shading flag
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> shade(boolean shade) {
        this.shade = shade;
        return this;
    }

    /**
     * Sets the horizontal texture-flip flag copied to the pending sprite at {@link #endSprite()}.
     *
     * @param flipU {@code true} to mark the U axis as flipped
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> flipU(boolean flipU) {
        this.flipU = flipU;
        return this;
    }

    /**
     * Sets the vertical texture-flip flag copied to the pending sprite at {@link #endSprite()}.
     *
     * @param flipV {@code true} to mark the V axis as flipped
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> flipV(boolean flipV) {
        this.flipV = flipV;
        return this;
    }

    /**
     * Sets the ambient-occlusion flag copied to the pending sprite at {@link #endSprite()}.
     *
     * @param ambientOcclusion {@code true} to mark the face for ambient occlusion
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> ambientOcclusion(boolean ambientOcclusion) {
        this.ambientOcclusion = ambientOcclusion;
        return this;
    }

    /**
     * Sets the culling flag copied to the pending sprite at {@link #endSprite()}.
     *
     * @param culled {@code true} to mark the face as culled
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> culled(boolean culled) {
        this.culled = culled;
        return this;
    }

    /**
     * Sets the emission flag copied to the pending sprite at {@link #endSprite()}.
     *
     * @param emissive {@code true} to mark the face as emissive
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> emissive(boolean emissive) {
        this.emissive = emissive;
        return this;
    }

    /**
     * Sets the four-component face color retained by the next sprite.
     *
     * @param color vector to share, or {@code null} to use all ones when the sprite is created
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> color(Vector4f color) {
        this.color = color;
        return this;
    }

    /**
     * Sets the four-component ambient coefficient retained by the next sprite.
     *
     * @param ambient vector to share, or {@code null} to use all ones when the sprite is created
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> ambient(Vector4f ambient) {
        this.ambient = ambient;
        return this;
    }

    /**
     * Sets the four-component specular coefficient retained by the next sprite.
     *
     * @param specular vector to share, or {@code null} to use all ones when the sprite is created
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> specular(Vector4f specular) {
        this.specular = specular;
        return this;
    }

    /**
     * Drops the accumulated sprites and completed sets. Attributes of the pending face and pending set data are retained.
     */
    public void clearCache() {
        sprites.clear();
        spriteSets.clear();
    }

    /**
     * Records a set containing the accumulated sprites in insertion order, first appending the pending face if its texture ID is non-null.
     * The new set owns its array and shares its sprite entries with earlier frames. The accumulated list remains available for the next set.
     *
     * @return the newly appended set
     * @throws IllegalArgumentException if there is no sprite to include
     */
    public SpriteSet endSpriteSet() {
        if (textureId != null) {endSprite();}
        SpriteSet spriteSet = new SpriteSet(currentSpriteSetData, sprites.toArray(new Sprite[0]));
        this.currentSpriteSetData = null;
        this.spriteSets.add(spriteSet);
        return spriteSet;
    }

    /**
     * Drops the list of completed sets while retaining the accumulated sprites, pending face and pending set data.
     *
     * @return this builder
     */
    public SpriteSetBuilder<TextureIdentifier> clearCachedSets() {
        this.spriteSets.clear();
        return this;
    }
}
