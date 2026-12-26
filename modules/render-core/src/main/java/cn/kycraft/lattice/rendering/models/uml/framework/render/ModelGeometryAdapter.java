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
     * Produces replacements for the supplied source vertices. GPU-driven adapters may leave
     * the map empty to retain source geometry for later deformation.
     *
     * @param model source model and its binding data
     * @param skeleton evaluated instance used for geometry adaptation
     * @param vertices source vertices
     * @return replacements keyed by original vertex; an absent entry keeps that source vertex
     */
    HashMap<Vertex, Vertex> transformVertices(Model model, SkeletonInstance skeleton, Vertex[] vertices);
    /**
     * Selects meshes for the render resource. An adapter can reuse the supplied mesh array.
     *
     * @param model source model
     * @param skeleton current skeleton instance
     * @param meshes render meshes for that pose
     * @return mesh geometry to pass to the render resource
     */
    Mesh[] transformMeshes(Model model, SkeletonInstance skeleton, Mesh[] meshes);
    /**
     * Selects the binding function used during CPU deformation of a source vertex.
     *
     * @param model model owning the vertex
     * @param skeleton skeleton instance supplying bone transforms
     * @param vertex source vertex and its binding data
     * @return the deformation function, or null to skip a replacement for this vertex
     */
    BoneBindingFunc getBoneBindingFunc(Model model, SkeletonInstance skeleton, Vertex vertex);
}
