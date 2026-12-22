package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;

import java.util.List;
import java.util.Optional;

/**
 * Defines a directed transition between states in the same animation layer.
 * The configured completion, trigger, and guard requirements must all hold to fire.
 * The trigger names a boolean state variable; guard and fire-action IDs resolve through
 * {@link cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.function.FsmFunctionLibrary}.
 * The constructor retains the supplied guard and action lists in declaration order.
 *
 * @param id identifier of this transition in its layer
 * @param from ID of the source state
 * @param to ID of the destination state
 * @param triggerOn optional boolean state-variable name to check on the current tick
 * @param whenComplete whether to wait for the source state's duration in ticks to elapse
 * @param crossFadeSeconds cross-fade duration in seconds; zero or less switches immediately
 * @param when guard IDs tested in order until one fails
 * @param onFire action IDs invoked in order when the transition starts
 */
public record TransitionDefinition(
        String id,
        String from,
        String to,
        Optional<String> triggerOn,
        boolean whenComplete,
        float crossFadeSeconds,
        List<Id> when,
        List<Id> onFire
) {

    /**
     * Codec for a transition object with required {@code id}, {@code from}, and {@code to}.
     * The optional {@code trigger_on} names a state variable, {@code when_complete} defaults
     * to {@code false}, and {@code cross_fade_seconds} defaults to {@code 0.0}.
     * The optional {@code when} and {@code on_fire} fields are ordered lists of IDs and
     * default to empty lists.
     */
    public static final Codec<TransitionDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(TransitionDefinition::id),
            Codec.STRING.fieldOf("from").forGetter(TransitionDefinition::from),
            Codec.STRING.fieldOf("to").forGetter(TransitionDefinition::to),
            Codec.STRING.optionalFieldOf("trigger_on").forGetter(TransitionDefinition::triggerOn),
            Codec.BOOL.optionalFieldOf("when_complete", false).forGetter(TransitionDefinition::whenComplete),
            Codec.FLOAT.optionalFieldOf("cross_fade_seconds", 0f).forGetter(TransitionDefinition::crossFadeSeconds),
            Id.CODEC.listOf().optionalFieldOf("when", List.of()).forGetter(TransitionDefinition::when),
            Id.CODEC.listOf().optionalFieldOf("on_fire", List.of()).forGetter(TransitionDefinition::onFire)
    ).apply(instance, TransitionDefinition::new));
}
