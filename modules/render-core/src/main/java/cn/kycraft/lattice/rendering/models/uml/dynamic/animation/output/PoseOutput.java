package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.Continuity;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetContinuityHint;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Model-pose result produced for one logical revision.
 *
 * <p>The wrapper separates the target output contract from the FSM pose composition type.
 * It retains the supplied {@link Pose} by reference. The pose snapshots its channel maps;
 * each {@link Pose.Bone} copies its input transform, but exposes that mutable copy.
 * Treat stored transforms as read-only when sharing this output. The optional continuity
 * hint lets an FSM mark a loop seam as discontinuous without adding FSM types to the
 * generic Scope contract.
 *
 * @param pose pose snapshot retained by reference
 * @param continuityHint requested sampling continuity, or {@code null} for the default selection
 */
public record PoseOutput(
        Pose pose,
        @Nullable Continuity continuityHint
) implements TargetContinuityHint {

    /**
     * Wraps a pose and its optional continuity selection for publication.
     *
     * @param pose non-null pose to retain
     * @param continuityHint requested continuity, or {@code null} to use the default selection
     * @throws NullPointerException if the pose is null
     */
    public PoseOutput {
        Objects.requireNonNull(pose, "pose");
    }

    /**
     * Wraps a pose using the publication factory's normal continuity selection.
     *
     * @param pose non-null pose to retain by reference
     * @throws NullPointerException if the pose is null
     */
    public PoseOutput(Pose pose) {
        this(pose, null);
    }

    /**
     * Creates a pose output with no animation channels.
     *
     * @return an output wrapping the shared empty pose with no continuity hint
     */
    public static PoseOutput empty() {
        return new PoseOutput(Pose.empty());
    }
}
