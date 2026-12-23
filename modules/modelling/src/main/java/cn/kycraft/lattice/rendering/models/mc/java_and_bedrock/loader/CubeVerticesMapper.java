package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader;

import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCMeshData;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.util.Direction;
import cn.kycraft.lattice.rendering.models.mc.util.box_layer.FaceInfo;
import cn.kycraft.lattice.rendering.models.mc.util.box_layer.VertexCorner;
import cn.kycraft.lattice.rendering.models.uml.loaders.VertexBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Loader;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.HashMap;

/** Builds shared cube vertices and directional meshes from face mappings. */
public class CubeVerticesMapper {

    /** Number of corners in a cuboid. */
    public static final int NUM_VERTICES = 8;

    private final HashMap<FaceInfo.VertexInfo, VertexBuilder> vertexCluster;

    private final HashMap<Direction, MCMeshBuilder> meshes;

    @Getter
    @Setter
    private String boneName;

    /**
     * Creates a mapper for a cuboid.
     *
     * @param min minimum cuboid corner
     * @param size cuboid size along each axis
     */
    public CubeVerticesMapper(Vector3f min, Vector3f size) {
        boneName = null;
        vertexCluster = new HashMap<>();
        meshes = new HashMap<>();
        Vector3f max = new Vector3f(min).add(size);
        for (int i = 0; i < NUM_VERTICES; i++) {
            VertexCorner xCorner = (i & 1) == 0 ? VertexCorner.MIN_X : VertexCorner.MAX_X;
            VertexCorner yCorner = (i & 2) == 0 ? VertexCorner.MIN_Y : VertexCorner.MAX_Y;
            VertexCorner zCorner = (i & 4) == 0 ? VertexCorner.MIN_Z : VertexCorner.MAX_Z;
            FaceInfo.VertexInfo vPos = new FaceInfo.VertexInfo(xCorner, yCorner, zCorner);
            Vector3f pos = new Vector3f(
                    xCorner == VertexCorner.MIN_X ? min.x() : max.x(),
                    yCorner == VertexCorner.MIN_Y ? min.y() : max.y(),
                    zCorner == VertexCorner.MIN_Z ? min.z() : max.z()
            );
            VertexBuilder builder = new VertexBuilder();
            builder.setPosition(pos);
            vertexCluster.put(vPos, builder);
        }
    }

    /**
     * Adds or replaces the mapping for one cube face.
     *
     * @param uvOrg origin of the face UV rectangle
     * @param uvSize size of the face UV rectangle
     * @param material face material
     * @param direction cube face direction
     * @param uvRotation UV rotation applied to the face
     * @param transform optional face transform
     * @param data optional model-specific face data
     * @param flipU whether to reverse the U coordinates
     * @param flipV whether to reverse the V coordinates
     */
    public void map(Vector2f uvOrg, Vector2f uvSize, Material material, Direction direction,
                    float uvRotation, @Nullable Transform transform, @Nullable MCMeshData data,
                    boolean flipU, boolean flipV) {
        MCMeshBuilder meshBuilder = new MCMeshBuilder(uvOrg, uvSize, direction, uvRotation);
        if (flipU) {
            meshBuilder.flipU();
        }
        if (flipV) {
            meshBuilder.flipV();
        }
        meshBuilder.setMaterial(material);
        meshBuilder.setData(data);
        if (transform != null) {
            meshBuilder.setTransform(transform);
        }
        meshes.put(direction, meshBuilder);
    }

    /**
     * Builds the mapped meshes and shared vertices.
     *
     * @param loader vertex loader used to construct the final vertices
     * @return mapped meshes and vertices
     */
    public Pair<Collection<Mesh>, Collection<Vertex>> build(Loader loader) {
        HashMap<Direction, Pair<Mesh, FaceInfo.VertexInfo[]>> builtMeshes = new HashMap<>();
        meshes.forEach((k, v) -> builtMeshes.put(k, v.build(vertexCluster)));
        HashMap<FaceInfo.VertexInfo, Vertex> builtVertices = new HashMap<>();

        final String bName = boneName;
        vertexCluster.forEach((k, v) -> {
                    if (bName != null) {v.bone(bName);}
                    builtVertices.put(k, v.build(loader));
                }
        );

        builtMeshes.forEach((k, v) -> {
                Mesh mesh = v.getFirst();
                FaceInfo.VertexInfo[] vertexInfos = v.getSecond();
                for (int i = 0; i < vertexInfos.length; i++) {
                    Vertex vertex = builtVertices.get(vertexInfos[i]);
                    mesh.getVertices()[i] = vertex;
                }
        });
        return Pair.of(builtMeshes.values().stream().map(Pair::getFirst).toList(), builtVertices.values());
    }
}
