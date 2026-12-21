package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Evaluates an ordered list of controller routes against the same pre-step observations.
 *
 * <p>Each route stages one step, and the coordinator returns those steps as a
 * {@link ControllerRound} for the caller to finish.
 */
public final class ControllerCoordinator {

    private final List<ControllerRoute> routes;

    /**
     * Captures the supplied route order in a private list and keeps the route objects by reference.
     *
     * @param routes non-null ordered list of non-null routes, typically {@link ControllerBinding} instances
     * @throws NullPointerException if the list or a route is null
     */
    public ControllerCoordinator(List<? extends ControllerRoute> routes) {
        this.routes = List.copyOf(Objects.requireNonNull(routes, "routes"));
    }

    /**
     * Creates a coordinator for an animation scope with no controllers.
     *
     * @return a coordinator that stages empty rounds
     */
    public static ControllerCoordinator empty() {
        return new ControllerCoordinator(List.of());
    }

    /**
     * Evaluates every route in registration order using the same context.
     *
     * <p>If evaluation throws a runtime exception, previously evaluated steps are discarded in
     * reverse order. Runtime failures from that rollback are attached as suppressed exceptions
     * to the original failure, and rollback continues for earlier steps.
     *
     * @param context non-null shared pre-step context
     * @return the staged round, with its state updates pending commit
     */
    public ControllerRound evaluate(ControllerEvaluationContext context) {
        Objects.requireNonNull(context, "context");
        List<ControllerStep> steps = new ArrayList<>(routes.size());
        try {
            for (ControllerRoute route : routes) {
                steps.add(route.evaluate(context));
            }
        } catch (RuntimeException failure) {
            for (int index = steps.size() - 1; index >= 0; index--) {
                try {
                    steps.get(index).discard();
                } catch (RuntimeException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
        return new ControllerRound(steps);
    }
}
