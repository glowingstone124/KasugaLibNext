package cn.kycraft.lattice.rendering.effect.shader;

/**
 * Aggregate CPU-side source preparation metrics for generated shaders.
 *
 * @param workers worker count
 * @param queueCapacity preparation queue capacity
 * @param activeJobs active job count
 * @param queuedJobs queued job count
 * @param completedJobs completed job count
 * @param cancelledJobs cancelled job count
 * @param rejectedJobs rejected job count
 * @param failedJobs failed job count
 * @param totalNanos total preparation time
 * @param maxNanos longest preparation time
 * @param requestedWorkers requested worker count
 * @param availableProcessors available processor count
 */
public record ShaderPreparationStats(
        int workers,
        int queueCapacity,
        int activeJobs,
        int queuedJobs,
        long completedJobs,
        long cancelledJobs,
        long rejectedJobs,
        long failedJobs,
        long totalNanos,
        long maxNanos,
        int requestedWorkers,
        int availableProcessors
) {}
