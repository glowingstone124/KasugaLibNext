package cn.kycraft.lattice.rendering.models.mc.util.box_layer;

import lombok.Getter;

import java.util.HashMap;

/** Associates a cube face's vertex corners with their UV corners. */
@Getter
public class FaceUVInfo {

    private final FaceInfo info;

    private final HashMap<FaceInfo.VertexInfo, UVCorner> uv;

    /**
     * Builds UV corner mappings for a face.
     *
     * @param info face information to map
     */
    public FaceUVInfo(FaceInfo info) {
        this.info = info;
        this.uv = new HashMap<>();
        for(FaceInfo.VertexInfo vInfo : info.getCorners()) {
            uv.put(vInfo, UVCorner.getCorner(vInfo, info.getDirection()));
        }
    }
}
