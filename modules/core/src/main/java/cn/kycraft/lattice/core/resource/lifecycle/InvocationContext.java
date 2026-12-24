package cn.kycraft.lattice.core.resource.lifecycle;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Identifies one lifecycle invocation and the executors assigned to preparation and
 * publication. A neutral invocation uses {@link LogicalSide#NONE}.
 *
 * @param scopeId identity of the resource scope
 * @param generation positive generation number within that scope
 * @param event lifecycle event being handled
 * @param side concrete logical side or {@link LogicalSide#NONE}
 * @param preparationExecutor executor for snapshot capture and consumer preparation
 * @param publicationExecutor executor for publication and discard cleanup
 */
public record InvocationContext(String scopeId, long generation, ResourceEvent event, LogicalSide side,
                                Executor preparationExecutor, Executor publicationExecutor) {
    /**
     * Creates an invocation for a concrete generation and logical side.
     *
     * @param scopeId resource scope identifier
     * @param generation positive generation number
     * @param event lifecycle event
     * @param side concrete client, server or neutral side
     * @param preparationExecutor executor for preparation work
     * @param publicationExecutor executor for publishing and releasing owned resources
     * @throws IllegalArgumentException if the generation is less than one or the side is {@link LogicalSide#BOTH}
     * @throws NullPointerException if the scope ID, event, side or either executor is null
     */
    public InvocationContext {
        Objects.requireNonNull(scopeId); Objects.requireNonNull(event); Objects.requireNonNull(side);
        Objects.requireNonNull(preparationExecutor); Objects.requireNonNull(publicationExecutor);
        if (side == LogicalSide.BOTH || generation < 1) throw new IllegalArgumentException("Concrete invocation required");
    }
    /**
     * Creates an equivalent invocation with the neutral side; it retains the scope,
     * generation, event and both executor references.
     *
     * @return a new context with {@link LogicalSide#NONE}
     */
    public InvocationContext neutral() { return new InvocationContext(scopeId, generation, event, LogicalSide.NONE, preparationExecutor, publicationExecutor); }
}
