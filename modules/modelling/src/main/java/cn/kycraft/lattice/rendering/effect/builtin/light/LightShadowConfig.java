package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.inject.auto_configure.Configurable;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
import jakarta.inject.Singleton;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Per-view shadow atlas and rectangular emitter sampling budgets in the client config. */
@Singleton
@BeanOnlyIn.Client
public final class LightShadowConfig implements Configurable {
    record Settings(int budget, int resolution, int memoryBudgetMiB, double density, int filterSamples) {}
    private static final Settings DEFAULT = new Settings(64, 512, 256, 2, 12);
    private static volatile LightShadowConfig current;
    private ModConfigSpec.IntValue budget;
    private ModConfigSpec.IntValue resolution;
    private ModConfigSpec.IntValue memoryBudgetMiB;
    private ModConfigSpec.DoubleValue density;
    private ModConfigSpec.IntValue filterSamples;

    @Override
    public void configureClient(ModConfigSpec.Builder builder) {
        builder.push("world_lights");
        budget = builder.comment("Maximum shadow maps per view before texture and memory limits are applied.")
                .defineInRange("shadow_map_budget", DEFAULT.budget, 0, Integer.MAX_VALUE);
        resolution = builder.comment("Pixels per side of each map. Doubling this uses four times the atlas memory.")
                .defineInRange("shadow_resolution", DEFAULT.resolution, 128, 4096);
        memoryBudgetMiB = builder.comment("Conservative per-view shadow atlas memory cap, including three color and depth layers.")
                .defineInRange("shadow_memory_budget_mib", DEFAULT.memoryBudgetMiB, 0, 16384);
        density = builder.comment("Target samples along each block of a shadowed area light. The map budget is shared.")
                .defineInRange("area_samples_per_block", DEFAULT.density, 0.0625, 256);
        filterSamples = builder.comment("Extra penumbra taps for area shadows. Zero keeps bilinear filtering.")
                .defineInRange("area_filter_samples", DEFAULT.filterSamples, 0, 128);
        builder.pop();
        current = this;
    }

    static Settings settings() {
        LightShadowConfig config = current;
        if (config == null) return DEFAULT;
        return new Settings(config.budget.getAsInt(), config.resolution.getAsInt(), config.memoryBudgetMiB.getAsInt(),
                config.density.getAsDouble(), config.filterSamples.getAsInt());
    }
}
