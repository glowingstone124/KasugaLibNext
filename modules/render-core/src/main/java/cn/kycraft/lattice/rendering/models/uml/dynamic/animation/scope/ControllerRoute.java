package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Coordinator-facing bridge for staging a controller's contribution to one logical step.
 *
 * <p>To add a controller to an animation scope, implement a {@link RuntimeController} and
 * register its {@link ControllerBinding}. The coordinator evaluates that binding as a route
 * and holds the result in the pending {@link ControllerRound}.
 */
public interface ControllerRoute {

    /**
     * Stages this controller's commands, events, and state hooks for a pending round.
     *
     * @param context shared pre-step logical transition, frozen inputs, and playback observations
     * @return the staged controller step for the round to commit or discard
     */
    ControllerStep evaluate(ControllerEvaluationContext context);
}
