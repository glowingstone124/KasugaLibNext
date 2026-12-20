package cn.kycraft.lattice.rendering.effect.post;

import cn.kycraft.lattice.rendering.effect.DuplicatePolicy;
import cn.kycraft.lattice.rendering.effect.PipelineRegistration;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineRegistry;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** Standard entry point for passes running in the semantic POST_PROCESS stage. */
public final class PostProcessPipelineRegistry {
    private PostProcessPipelineRegistry() {}

    /**
     * Registers a client pass with the world render pipeline. Each invocation uses
     * the current view's target pool and restores the main target even if the pass throws.
     *
     * @param owner resource ID identifying the caller that owns this registration
     * @param descriptor descriptor selecting the post-process phase
     * @param duplicatePolicy whether to reject or replace an existing registration
     * @param pass work to execute with the current view's post-process context
     * @return the owned handle for the registered pipeline
     * @throws NullPointerException if any argument is null
     * @throws IllegalArgumentException if the descriptor does not select the post-process phase
     * @throws IllegalStateException if the ID is already registered and the policy rejects duplicates
     */
    public static PipelineRegistration register(
            ResourceLocation owner,
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            PostProcessPass pass
    ) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(duplicatePolicy, "duplicatePolicy");
        Objects.requireNonNull(pass, "pass");
        if (descriptor.phase().orElse(null) != RenderPhase.POST_PROCESS) {
            throw new IllegalArgumentException("Post-process pipelines must use RenderPhase.POST_PROCESS");
        }
        return WorldRenderPipelineRegistry.register(owner, descriptor, duplicatePolicy, world -> {
            PostProcessContext context = new PostProcessContext(
                    world, PostProcessTargetPool.forView(world.viewId())
            );
            try {
                pass.process(context);
            } finally {
                context.restoreMainTarget();
            }
        });
    }
}
