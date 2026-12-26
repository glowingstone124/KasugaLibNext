package cn.kycraft.lattice.rendering.models.uml.structure.material;

import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector4f;

import java.util.Objects;

/**
 * One material face with a texture, four UV corners, optional format data and mutable rendering attributes.
 * Equality compares texture, UVs, format data and face color; mutable colors and UVs can change its hash code.
 */
public class Sprite {

    /**
     * Texture reference shared with the caller.
     */
    @Getter
    private final Texture texture;

    /**
     * UV references in top-left, top-right, bottom-right and bottom-left order.
     */
    @Getter
    private final Vector2f uv0, uv1, uv2, uv3; // Left Top, Right Top, Right Bottom, Left Bottom

    /**
     * Optional format-specific data attached to this face.
     */
    @Getter
    private final SpriteData data;

    /**
     * Four-component face color, ambient coefficient and specular coefficient. Each defaults to a separate all-ones vector if omitted.
     */
    public Vector4f color, ambient, specular;
    /**
     * Whether this face is marked for shading.
     */
    public boolean shade;
    /**
     * Horizontal and vertical texture-flip flags.
     */
    public boolean flipU, flipV;
    /**
     * Whether this face is marked for ambient occlusion.
     */
    public boolean ambientOcclusion;
    /**
     * Whether this face is marked as culled.
     */
    public boolean culled;
    /**
     * Whether this face is marked as emissive.
     */
    public boolean emissive;


    /**
     * Creates a face with shading and ambient occlusion enabled and both flips, culling and emission cleared.
     * Supplied texture, corner vectors, color vectors and format data are retained by reference.
     *
     * @param texture face texture
     * @param uv0 top-left UV
     * @param uv1 top-right UV
     * @param uv2 bottom-right UV
     * @param uv3 bottom-left UV
     * @param color face color, or {@code null} for all ones
     * @param ambient ambient coefficient, or {@code null} for all ones
     * @param specular specular coefficient, or {@code null} for all ones
     * @param data optional format-specific data
     */
    public Sprite(Texture texture, Vector2f uv0, Vector2f uv1, Vector2f uv2, Vector2f uv3, @Nullable Vector4f color, @Nullable Vector4f ambient, @Nullable Vector4f specular, @Nullable SpriteData data) {
        this.texture = texture;
        this.uv0 = uv0;
        this.uv1 = uv1;
        this.uv2 = uv2;
        this.uv3 = uv3;
        this.color = color != null ? color : new Vector4f(1, 1, 1, 1);
        this.ambient = ambient != null ? ambient : new Vector4f(1, 1, 1, 1);
        this.specular = specular != null ? specular : new Vector4f(1, 1, 1, 1);
        this.shade = true;
        this.flipU = false;
        this.flipV = false;
        this.ambientOcclusion = true;
        this.culled = false;
        this.emissive = false;
        this.data = data;
    }

    /**
     * Compares texture, four UVs, format data and face color. Lighting coefficients and rendering flags are independent of equality.
     *
     * @param obj object to compare
     * @return whether the other object is a sprite with equal comparison fields
     */
    @Override
    public boolean equals(Object obj) {
        return this == obj ||
                (obj instanceof Sprite other &&
                Objects.equals(this.texture, other.texture) &&
                Objects.equals(this.uv0, other.uv0) &&
                Objects.equals(this.uv1, other.uv1) &&
                Objects.equals(this.uv2, other.uv2) &&
                Objects.equals(this.uv3, other.uv3) &&
                Objects.equals(this.data, other.data) &&
                Objects.equals(this.color, other.color));
    }

    /**
     * Hashes the same texture, corner, data and face-color fields as {@link #equals(Object)}.
     *
     * @return the hash of the current comparison fields
     */
    @Override
    public int hashCode() {
        return Objects.hash(texture, uv0, uv1, uv2, uv3, data, color);
    }
}
