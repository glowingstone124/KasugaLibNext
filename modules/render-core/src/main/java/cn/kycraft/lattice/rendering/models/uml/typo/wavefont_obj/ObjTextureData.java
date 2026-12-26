package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj;

import lombok.Getter;
import org.joml.Vector3f;

/**
 * Material definition produced by an OBJ material library. The values preserve the
 * MTL coefficients and map identifiers for an adapter to interpret. Supplied color
 * and transmission vectors are stored and returned by reference, not copied.
 */
@Getter
public class ObjTextureData {

    private final String name;

    private final Vector3f Ka, Kd, Ks, Tf;

    private final float Ns, Ni, d;

    private final String map_Kd, map_Ka, map_Ks;

    private final String map_Bump, map_Pr, map_Ke;
    private final Vector3f Ke;
    private final float Pr;

    private final int illum;


    /**
     * Creates a material with the three classic color maps, zero emission and roughness 0.75. The optional bump, roughness and emissive maps are left unset.
     *
     * @param name MTL material name
     * @param ka ambient color (Ka)
     * @param kd diffuse color (Kd)
     * @param ks specular color (Ks)
     * @param tf transmission filter (Tf)
     * @param ns specular exponent (Ns)
     * @param ni optical density (Ni)
     * @param d dissolve or opacity (d)
     * @param illum MTL illumination model
     * @param map_Kd diffuse-map reference, or null
     * @param map_Ka ambient-map reference, or null
     * @param map_Ks specular-map reference, or null
     */
    public ObjTextureData(String name,
                          Vector3f ka,
                          Vector3f kd,
                          Vector3f ks,
                          Vector3f tf,
                          float ns,
                          float ni,
                          float d,
                          int illum,
                          String map_Kd,
                          String map_Ka,
                          String map_Ks) {
        this(name, ka, kd, ks, tf, ns, ni, d, illum, map_Kd, map_Ka, map_Ks, null, null, null);
    }

    /**
     * Creates a material with optional bump, roughness and emissive maps, a zero emissive vector and roughness 0.75.
     *
     * @param name MTL material name
     * @param ka ambient color (Ka)
     * @param kd diffuse color (Kd)
     * @param ks specular color (Ks)
     * @param tf transmission filter (Tf)
     * @param ns specular exponent (Ns)
     * @param ni optical density (Ni)
     * @param d dissolve or opacity (d)
     * @param illum MTL illumination model
     * @param map_Kd diffuse-map reference, or null
     * @param map_Ka ambient-map reference, or null
     * @param map_Ks specular-map reference, or null
     * @param map_Bump bump-map reference, or null
     * @param map_Pr roughness-map reference, or null
     * @param map_Ke emissive-map reference, or null
     */
    public ObjTextureData(String name,
                          Vector3f ka,
                          Vector3f kd,
                          Vector3f ks,
                          Vector3f tf,
                          float ns,
                          float ni,
                          float d,
                          int illum,
                          String map_Kd,
                          String map_Ka,
                          String map_Ks,
                          String map_Bump,
                          String map_Pr,
                          String map_Ke) {
        this(name, ka, kd, ks, tf, ns, ni, d, illum, map_Kd, map_Ka, map_Ks,
                map_Bump, map_Pr, map_Ke, new Vector3f(), .75f);
    }

    /**
     * Stores the supplied coefficients and map references directly. The constructor preserves the caller's scalar values and vector references.
     *
     * @param name MTL material name
     * @param ka ambient color (Ka)
     * @param kd diffuse color (Kd)
     * @param ks specular color (Ks)
     * @param tf transmission filter (Tf)
     * @param ns specular exponent (Ns)
     * @param ni optical density (Ni)
     * @param d dissolve or opacity (d)
     * @param illum MTL illumination model
     * @param map_Kd diffuse-map reference, or null
     * @param map_Ka ambient-map reference, or null
     * @param map_Ks specular-map reference, or null
     * @param map_Bump bump-map reference, or null
     * @param map_Pr roughness-map reference, or null
     * @param map_Ke emissive-map reference, or null
     * @param ke emissive color (Ke)
     * @param pr roughness value (Pr)
     */
    public ObjTextureData(String name, Vector3f ka, Vector3f kd, Vector3f ks, Vector3f tf,
                          float ns, float ni, float d, int illum, String map_Kd, String map_Ka,
                          String map_Ks, String map_Bump, String map_Pr, String map_Ke,
                          Vector3f ke, float pr) {
        this.name = name;
        Ka = ka;
        Kd = kd;
        Ks = ks;
        Tf = tf;
        Ns = ns;
        Ni = ni;
        this.d = d;
        this.illum = illum;
        this.map_Kd = map_Kd;
        this.map_Ka = map_Ka;
        this.map_Ks = map_Ks;
        this.map_Bump = map_Bump;
        this.map_Pr = map_Pr;
        this.map_Ke = map_Ke;
        this.Ke = ke;
        this.Pr = pr;
    }
}
