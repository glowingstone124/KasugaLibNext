package cn.kycraft.lattice.rendering.models.uml.framework.render;

import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;

import java.util.HashMap;

/**
 * Model-to-renderer geometry adaptation, without scheduling or drawing.
 * An empty vertex map means unchanged geometry; absent keys retain the source
 * vertex. Returned meshes may borrow immutable model geometry. GPU-skinning
 * adapters may leave deformation to the render resource instead of transforming
 * vertices here. Bone binding selection must follow the model's binding data.
 */
public interface ModelGeometryAdapter {
    /**
     * Produces vertex replacements for the supplied skeletal pose.
     * @param model source model and its binding data
     * @param skeleton current instance pose
     * @param vertices source vertices for geometry adaptation
     * @return a map keyed by source vertices; absent entries retain the original geometry
     */
    HashMap<Vertex, Vertex> transformVertices(Model model, SkeletonInstance skeleton, Vertex[] vertices);
    /**
     * Selects the mesh geometry to send to the render backend.
     * @param model source model
     * @param skeleton current instance pose
     * @param meshes source render meshes for this pose
     * @return the adapted meshes, which may be the supplied array
     */
    Mesh[] transformMeshes(Model model, SkeletonInstance skeleton, Mesh[] meshes);
    /**
     * Selects CPU deformation for a vertex using the model's binding data.
     * @param model source model that owns the vertex
     * @param skeleton current instance pose
     * @param vertex source vertex
     * @return the binding function, or {@code null} to retain the vertex during CPU transformation
     */
    BoneBindingFunc getBoneBindingFunc(Model model, SkeletonInstance skeleton, Vertex vertex);
}
