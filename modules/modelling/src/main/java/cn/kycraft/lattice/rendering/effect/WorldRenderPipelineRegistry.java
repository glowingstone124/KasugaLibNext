package cn.kycraft.lattice.rendering.effect;

import cn.kycraft.lattice.rendering.effect.pipeline.CompiledRenderPipeline;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.ApiStatus;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Ordered registry behind owner-scoped render pipeline registrars. */
public final class WorldRenderPipelineRegistry {
    private static final PipelineRegistryCore<RenderLevelStageEvent.Stage, PipelineEntry> PIPELINES =
            new PipelineRegistryCore<>();
    private static final Map<RenderLevelStageEvent.Stage, CachedPipelines> SNAPSHOTS =
            new ConcurrentHashMap<>();

    private WorldRenderPipelineRegistry() {}

    /**
     * Compiles the descriptor and installs a pipeline at its configured NeoForge stage.
     * The registration ID is shared across stages and owners; the duplicate policy
     * controls whether an existing entry for that ID can be replaced.
     *
     * @param owner resource ID that identifies the registering caller
     * @param descriptor pipeline ID, phase or stage, priority, and rendering configuration
     * @param duplicatePolicy policy for an already registered ID
     * @param pipeline callback invoked for the configured world render stage
     * @return the handle used to inspect or close this registration
     * @throws NullPointerException if an argument is null
     * @throws IllegalStateException if the ID is already registered and the policy rejects duplicates
     */
    public static PipelineRegistration register(
            ResourceLocation owner,
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            WorldRenderPipeline pipeline
    ) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(duplicatePolicy, "duplicatePolicy");
        Objects.requireNonNull(pipeline, "pipeline");
        CompiledRenderPipeline compiled = new CompiledRenderPipeline(descriptor);
        PipelineRegistryCore.Registration registration = PIPELINES.register(
                owner, descriptor.id(), descriptor.stage(), descriptor.priority(), duplicatePolicy,
                new PipelineEntry(descriptor, compiled, pipeline)
        );
        return new PipelineRegistration() {
            @Override public ResourceLocation id() { return registration.id(); }
            @Override public ResourceLocation owner() { return registration.owner(); }
            @Override public boolean isActive() { return registration.isActive(); }
            @Override public RenderPipelineDescriptor descriptor() { return descriptor; }
            @Override public CompiledRenderPipeline compiledPipeline() { return compiled; }
            @Override public void close() { registration.close(); }
        };
    }

    /**
     * Checks for a live registration with this ID at any stage.
     *
     * @param id pipeline ID to look up
     * @return whether the registry contains an entry for the ID
     * @throws NullPointerException if the ID is null
     */
    public static boolean isRegistered(ResourceLocation id) {
        return PIPELINES.isRegistered(id);
    }

    /**
     * Counts the live registrations across all world render stages.
     *
     * @return the number of registered pipelines
     */
    public static int size() {
        return PIPELINES.size();
    }

    /** Stable, immutable snapshot in final render order. */
    @ApiStatus.Internal
    public static List<RegisteredPipeline> pipelines(RenderLevelStageEvent.Stage stage) {
        Objects.requireNonNull(stage, "stage");
        long version = PIPELINES.version();
        CachedPipelines cached = SNAPSHOTS.get(stage);
        if (cached != null && cached.version == version) return cached.pipelines;

        List<RegisteredPipeline> pipelines = PIPELINES.entries(stage).stream()
                .map(entry -> new RegisteredPipeline(
                        entry.owner(), entry.pipeline().descriptor(), entry.pipeline().compiled(),
                        entry.pipeline().pipeline()
                ))
                .sorted(Comparator
                        .comparingInt((RegisteredPipeline entry) -> semanticStageOrder(entry.descriptor()))
                        .thenComparingInt(RegisteredPipeline::priority)
                        .thenComparing(entry -> entry.id().toString()))
                .toList();
        SNAPSHOTS.put(stage, new CachedPipelines(version, pipelines));
        return pipelines;
    }

    /**
     * Takes an unmodifiable diagnostic snapshot of all registrations. Entries are sorted
     * by stage name, then semantic phase (post-processing first, after-level last), then
     * ascending priority and pipeline ID text.
     *
     * @return the list of registered pipeline snapshots
     */
    public static List<RegisteredPipeline> pipelines() {
        return PIPELINES.entries().stream()
                .map(entry -> new RegisteredPipeline(
                        entry.owner(), entry.pipeline().descriptor(), entry.pipeline().compiled(),
                        entry.pipeline().pipeline()
                ))
                .sorted(Comparator
                        .comparing((RegisteredPipeline entry) -> entry.stage().toString())
                        .thenComparingInt(entry -> semanticStageOrder(entry.descriptor()))
                        .thenComparingInt(RegisteredPipeline::priority)
                        .thenComparing(entry -> entry.id().toString()))
                .toList();
    }

    private static int semanticStageOrder(RenderPipelineDescriptor descriptor) {
        if (descriptor.phase().orElse(null) == RenderPhase.POST_PROCESS) return 0;
        if (descriptor.phase().orElse(null) == RenderPhase.AFTER_LEVEL) return 2;
        return 1;
    }

    /**
     * Diagnostic snapshot of one registry entry. The snapshot can outlive its registration.
     *
     * @param owner caller that owns the entry
     * @param descriptor user-facing pipeline description
     * @param compiledPipeline compiled state for this descriptor
     * @param pipeline registered world-render callback
     */
    public record RegisteredPipeline(
            ResourceLocation owner,
            RenderPipelineDescriptor descriptor,
            CompiledRenderPipeline compiledPipeline,
            WorldRenderPipeline pipeline
    ) {
        /**
         * Returns the ID declared by the pipeline descriptor.
         *
         * @return the pipeline's registry key
         */
        public ResourceLocation id() { return descriptor.id(); }
        /**
         * Returns the NeoForge stage selected by the descriptor.
         *
         * @return the pipeline's world render stage
         */
        public RenderLevelStageEvent.Stage stage() { return descriptor.stage(); }
        /**
         * Returns the ordering priority within the same stage and semantic phase.
         *
         * @return the priority, with lower values listed first
         */
        public int priority() { return descriptor.priority(); }
    }

    private record PipelineEntry(
            RenderPipelineDescriptor descriptor,
            CompiledRenderPipeline compiled,
            WorldRenderPipeline pipeline
    ) {}

    private record CachedPipelines(long version, List<RegisteredPipeline> pipelines) {}
}
