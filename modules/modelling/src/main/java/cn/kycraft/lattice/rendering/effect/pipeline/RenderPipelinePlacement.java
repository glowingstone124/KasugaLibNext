package cn.kycraft.lattice.rendering.effect.pipeline;

import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.Objects;
import java.util.Optional;

/** Explicit placement of a pipeline in either Lattice's semantic phases or a native stage. */
public sealed interface RenderPipelinePlacement
        permits RenderPipelinePlacement.Semantic, RenderPipelinePlacement.Native {

    /**
     * Resolves the placement to the stage dispatched by NeoForge.
     * @return the native world render stage
     */
    RenderLevelStageEvent.Stage nativeStage();

    /**
     * Returns the Lattice phase when the placement was declared semantically.
     * @return the declared phase or an empty optional for direct native placement
     */
    Optional<RenderPhase> semanticPhase();

    /**
     * Places a pipeline in a named Lattice phase and retains that phase for ordering.
     * @param phase phase to use
     * @return placement mapped through the given phase
     */
    static RenderPipelinePlacement semantic(RenderPhase phase) {
        return new Semantic(phase);
    }

    /**
     * Places a pipeline directly at a NeoForge stage.
     * @param stage stage to use
     * @return placement with no associated semantic phase
     */
    static RenderPipelinePlacement nativeStage(RenderLevelStageEvent.Stage stage) {
        return new Native(stage);
    }

    /**
     * A semantic placement that retains its phase identity.
     * @param phase phase used to resolve the native stage and order the pipeline
     */
    record Semantic(RenderPhase phase) implements RenderPipelinePlacement {
        /**
         * Creates a semantic placement for a non-null phase.
         * @param phase semantic phase
         */
        public Semantic {
            Objects.requireNonNull(phase, "phase");
        }

        @Override
        public RenderLevelStageEvent.Stage nativeStage() {
            return phase.nativeStage();
        }

        @Override
        public Optional<RenderPhase> semanticPhase() {
            return Optional.of(phase);
        }
    }

    /**
     * A direct native placement without a semantic phase alias.
     * @param stage native stage dispatched by NeoForge
     */
    record Native(RenderLevelStageEvent.Stage stage) implements RenderPipelinePlacement {
        /**
         * Creates a direct placement for a non-null stage.
         * @param stage native world render stage
         */
        public Native {
            Objects.requireNonNull(stage, "stage");
        }

        @Override
        public RenderLevelStageEvent.Stage nativeStage() {
            return stage;
        }

        @Override
        public Optional<RenderPhase> semanticPhase() {
            return Optional.empty();
        }
    }
}
