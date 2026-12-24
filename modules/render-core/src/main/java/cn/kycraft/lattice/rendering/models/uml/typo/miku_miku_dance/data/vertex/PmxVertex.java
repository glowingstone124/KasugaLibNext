package cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.vertex;

import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.math.binding.SDEFData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.SDEFBoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.VertexData;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.bone.PmxBoneBinding;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Objects;

/**
 * A source vertex before conversion to render vertices. The loader groups entries by
 * position, raw binding type and binding value, but still reads each face corner's
 * normal and base UV from its original entry. The referenced data is mutable;
 * do not change an equality-relevant value while using the vertex as a map key.
 */
public class PmxVertex implements VertexData, SDEFBoneBindingData {

    /**
     * Position in PMX model units as read, before any backend scale is applied.
     */
    public final Vector3f position;
    /**
     * Authored normal in model space, stored without normalization by this vertex.
     */
    public final Vector3f normal;
    /**
     * Base texture coordinates in file order, separate from additional channels.
     */
    public final Vector2f uv;
    /**
     * Additional four-component channels in file order. A decoded vertex has as many
     * entries as the header declares, possibly none. The array and its vectors are live.
     */
    public final Vector4f[] additionalVec4f;
    /**
     * Original deformation tag: 0 for BDEF1, 1 for BDEF2, 2 for BDEF4, 3 for SDEF or
     * 4 for QDEF. This is the file tag, not the ordinal of the resolved binding type.
     */
    public final byte bindingType;
    /**
     * Decoded bone weights and deformation payload. In particular, SDEF input that
     * names the same bone twice is read as a single BDEF influence with its SDEF data retained.
     */
    public final PmxBoneBinding binding;
    /**
     * Per-vertex PMX outline-size multiplier, stored without conversion.
     */
    public final float edgeScale;

    /**
     * Stores the supplied vertex attributes. The vectors, channel array and bone binding
     * are retained by reference; construction neither copies them nor rescales them.
     *
     * @param position position in PMX model units
     * @param normal authored model-space normal
     * @param uv base texture coordinates
     * @param additionalVec4f additional four-component channels, in order
     * @param bindingType original PMX deformation tag
     * @param binding resolved weights and optional SDEF data
     * @param edgeScale outline-size multiplier
     */
    public PmxVertex(Vector3f position, Vector3f normal, Vector2f uv, Vector4f[] additionalVec4f, byte bindingType, PmxBoneBinding binding, float edgeScale) {
        this.position = position;
        this.normal = normal;
        this.uv = uv;
        this.additionalVec4f = additionalVec4f;
        this.bindingType = bindingType;
        this.binding = binding;
        this.edgeScale = edgeScale;
    }

    /**
     * Hashes the same position, deformation tag and binding used for vertex grouping.
     * Normals, texture channels and outline scale do not contribute.
     *
     * @return hash of the grouping values
     */
    @Override
    public int hashCode() {
        return Objects.hash(position, bindingType, binding);
    }

    /**
     * Compares the position, original deformation tag and binding value. Normals, base
     * UVs, additional channels and outline scale can differ between equal vertices.
     *
     * @param obj object to compare with this vertex
     * @return whether the other object is a PMX vertex with equal grouping values
     */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof PmxVertex v)) return false;
        return Objects.equals(position, v.position) &&
                bindingType == v.bindingType &&
                Objects.equals(binding, v.binding);
    }

    /**
     * Returns the binding's SDEF data without copying its vectors. A binding without
     * stored SDEF data returns the shared {@link PmxBoneBinding#EMPTY} sentinel.
     *
     * @return stored SDEF data or the shared fallback
     */
    @Override
    public SDEFData getSDEFData() {
        return binding.getSDEFData();
    }
}
