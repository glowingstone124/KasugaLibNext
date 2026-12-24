package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;

import java.util.List;

/**
 * Data-driven definition of an animation state machine. Stores typed {@link StateVarDefinition state vars},
 * structure (layers, states, transitions, pose targets), and behavior references (guards / actions / pose
 * resolution) resolved at runtime through
 * {@link cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.function.FsmFunctionLibrary}.
 *
 * <p>The record retains the supplied lists. The runtime factory visits layers in the order
 * of the definition.
 *
 * @param id identifier of this machine, which also scopes its inline variables
 * @param stateVars declarations of the machine's state variables
 * @param layers layers in build order
 */
public record StateMachineDefinition(
        Id id,
        List<StateVarDefinition> stateVars,
        List<LayerDefinition> layers
) {

    /**
     * Codec for a machine object with required {@code id} and {@code layers} fields.
     * The optional {@code state_vars} list defaults to an empty list.
     */
    public static final Codec<StateMachineDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Id.CODEC.fieldOf("id").forGetter(StateMachineDefinition::id),
            StateVarDefinition.CODEC.listOf().optionalFieldOf("state_vars", List.of()).forGetter(StateMachineDefinition::stateVars),
            LayerDefinition.CODEC.listOf().fieldOf("layers").forGetter(StateMachineDefinition::layers)
    ).apply(instance, StateMachineDefinition::new));
}
