package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler;

import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;

/**
 * Stage in the ordered pipeline of a model instance, accessed through its {@link ModelTickLoop}.
 */
public interface ModelTickLoopModule {

    /**
     * Performs the stage’s regular per-evaluation work. Pending index zero is the root; bone i occupies
     * index i + 1.
     *
     * @param model model being evaluated
     * @param transforms mutable pending slots: root at index zero, then bones in skeleton-array order
     * @param loop owning evaluation loop
     * @param deltaTime elapsed frame time in seconds
     */
    void tick(Model model, PendingTransform[] transforms, ModelTickLoop loop, float deltaTime);

    /**
     * Runs controller work immediately before a physics substep when invoked by the loop. The default
     * hook leaves the pose unchanged.
     *
     * @param model model being evaluated
     * @param loop active evaluation loop
     */
    default void beforePhysicsStep(Model model, ModelTickLoop loop) {}

    /**
     * Commits the physics-slot result after a shared solve and before suffix stages observe it. The
     * default implementation performs no commit.
     *
     * @param model model being evaluated
     * @param transforms mutable pending slots: root at index zero, then bones in skeleton-array order
     * @param loop active shared evaluation loop
     * @param deltaTime elapsed frame time in seconds
     */
    default void afterSharedPhysics(Model model, PendingTransform[] transforms,
                                    ModelTickLoop loop, float deltaTime) {}

    /**
     * Releases state owned by this stage when the loop is destroyed.
     *
     * @param model model whose stage resources are being cleaned up
     */
    void destroy(Model model);
}
