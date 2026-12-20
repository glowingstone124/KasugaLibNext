package cn.kycraft.lattice.rendering.effect.pipeline;

import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Stable semantic names for the standard NeoForge world render stages. */
public enum RenderPhase {
    /**
     * After the world sky is drawn.
     */
    AFTER_SKY(RenderLevelStageEvent.Stage.AFTER_SKY),
    /**
     * After the solid block layer is drawn.
     */
    AFTER_SOLID_BLOCKS(RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS),
    /**
     * After the mipmapped cutout block layer is drawn.
     */
    AFTER_CUTOUT_MIPPED_BLOCKS(RenderLevelStageEvent.Stage.AFTER_CUTOUT_MIPPED_BLOCKS_BLOCKS),
    /**
     * After the non-mipmapped cutout block layer is drawn.
     */
    AFTER_CUTOUT_BLOCKS(RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS),
    /**
     * After entities are drawn, before the block entity stage.
     */
    AFTER_ENTITIES(RenderLevelStageEvent.Stage.AFTER_ENTITIES),
    /**
     * After block entities are drawn.
     */
    AFTER_BLOCK_ENTITIES(RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES),
    /**
     * After the translucent block layer is drawn.
     */
    AFTER_TRANSLUCENT_BLOCKS(RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS),
    /**
     * After the tripwire render layer is drawn.
     */
    AFTER_TRIPWIRE_BLOCKS(RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS),
    /**
     * After world particles are drawn.
     */
    AFTER_PARTICLES(RenderLevelStageEvent.Stage.AFTER_PARTICLES),
    /**
     * After world weather is drawn.
     */
    AFTER_WEATHER(RenderLevelStageEvent.Stage.AFTER_WEATHER),
    /**
     * Fullscreen and scene-color processing at NeoForge's end-of-level stage. This semantic
     * group runs before direct native placements at that stage and before {@link #AFTER_LEVEL}.
     */
    POST_PROCESS(RenderLevelStageEvent.Stage.AFTER_LEVEL),
    /**
     * Final semantic group at NeoForge's end-of-level stage, after post-processing and direct placements.
     */
    AFTER_LEVEL(RenderLevelStageEvent.Stage.AFTER_LEVEL);

    private final RenderLevelStageEvent.Stage nativeStage;

    RenderPhase(RenderLevelStageEvent.Stage nativeStage) {
        this.nativeStage = nativeStage;
    }

    /**
     * Resolves this semantic phase to the native stage that dispatches it.
     * @return the mapped NeoForge stage; distinct phases may share the same stage
     */
    public RenderLevelStageEvent.Stage nativeStage() {
        return nativeStage;
    }
}
