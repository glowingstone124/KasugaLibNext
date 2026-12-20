package cn.kycraft.lattice.rendering.effect.pipeline;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Immutable scheduling descriptor with an independently reusable draw-state declaration. */
public final class RenderPipelineDescriptor {
    private final ResourceLocation id;
    private final RenderPipelinePlacement placement;
    private final int priority;
    private final RenderDrawState drawState;

    private RenderPipelineDescriptor(Builder builder) {
        id = Objects.requireNonNull(builder.id, "id");
        placement = Objects.requireNonNull(builder.placement, "placement");
        priority = builder.priority;
        drawState = builder.explicitDrawState == null
                ? builder.drawState.build()
                : builder.explicitDrawState;
    }

    /**
     * Starts a descriptor with priority zero and default draw state. Set a placement before building.
     * @param id pipeline registration identifier
     * @return a new builder
     */
    public static Builder builder(ResourceLocation id) {
        return new Builder(id);
    }

    /**
     * Starts a descriptor for a Lattice render phase.
     * @param id pipeline registration identifier
     * @param phase semantic phase that supplies the native render stage
     * @return a builder with the phase set
     */
    public static Builder builder(ResourceLocation id, RenderPhase phase) {
        return new Builder(id).placement(RenderPipelinePlacement.semantic(phase));
    }

    /**
     * Starts a descriptor directly at a NeoForge render stage.
     * @param id pipeline registration identifier
     * @param stage native stage used without assigning a semantic phase
     * @return a builder with the stage set
     */
    public static Builder builder(ResourceLocation id, RenderLevelStageEvent.Stage stage) {
        return new Builder(id).placement(RenderPipelinePlacement.nativeStage(stage));
    }

    /**
     * Returns the pipeline registration identifier.
     * @return the identifier
     */
    public ResourceLocation id() { return id; }
    /**
     * Returns the declared scheduling placement.
     * @return the semantic or native placement
     */
    public RenderPipelinePlacement placement() { return placement; }
    /**
     * Resolves the placement to a NeoForge render stage.
     * @return the native stage used to schedule this pipeline
     */
    public RenderLevelStageEvent.Stage stage() { return placement.nativeStage(); }
    /**
     * Identifies whether this descriptor declared a Lattice render phase.
     * @return the declared phase, or an empty optional for direct native placement
     */
    public Optional<RenderPhase> phase() { return placement.semanticPhase(); }
    /**
     * Returns the ordering weight used among pipelines in the same dispatch group.
     * @return priority, with lower values scheduled first
     */
    public int priority() { return priority; }
    /**
     * Exposes the reusable immutable draw-state declaration.
     * @return the geometry layout and render state
     */
    public RenderDrawState drawState() { return drawState; }

    /**
     * Starts an editable copy with the same identifier, placement, priority, and draw state.
     * @return a builder that leaves this descriptor unchanged
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Configures scheduling and draw state before creating an immutable descriptor.
     */
    public static final class Builder {
        private final ResourceLocation id;
        private RenderPipelinePlacement placement;
        private int priority;
        private RenderDrawState.Builder drawState = RenderDrawState.builder();
        private RenderDrawState explicitDrawState;

        private Builder(ResourceLocation id) {
            this.id = Objects.requireNonNull(id, "id");
        }

        private Builder(RenderPipelineDescriptor descriptor) {
            id = descriptor.id;
            placement = descriptor.placement;
            priority = descriptor.priority;
            explicitDrawState = descriptor.drawState;
            drawState = descriptor.drawState.toBuilder();
        }

        /**
         * Replaces the semantic or native placement.
         * @param value placement for the descriptor
         * @return this builder
         */
        public Builder placement(RenderPipelinePlacement value) {
            placement = Objects.requireNonNull(value, "placement");
            return this;
        }

        /**
         * Changes the ordering weight within a dispatch group.
         * @param value priority, with lower values scheduled first
         * @return this builder
         */
        public Builder priority(int value) {
            priority = value;
            return this;
        }

        /**
         * Replaces the draw state and uses it as the starting point for later edits.
         * @param value complete immutable draw state
         * @return this builder
         */
        public Builder drawState(RenderDrawState value) {
            explicitDrawState = Objects.requireNonNull(value, "drawState");
            drawState = value.toBuilder();
            return this;
        }

        /**
         * Applies a draw-state edit immediately to the configuration accumulated so far.
         * @param definition callback that edits the mutable draw-state builder
         * @return this builder
         */
        public Builder draw(Consumer<RenderDrawState.Builder> definition) {
            Objects.requireNonNull(definition, "definition").accept(drawState());
            return this;
        }

        /**
         * Switches to building draw state from the current mutable configuration.
         * @return the live builder, seeded from the most recently supplied draw state if any
         */
        public RenderDrawState.Builder drawState() {
            explicitDrawState = null;
            return drawState;
        }

        /**
         * Creates an immutable snapshot of this configuration.
         * @return the pipeline descriptor
         * @throws IllegalStateException if no placement was supplied
         */
        public RenderPipelineDescriptor build() {
            if (placement == null) throw new IllegalStateException("A render placement is required for " + id);
            return new RenderPipelineDescriptor(this);
        }
    }
}
