package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;

import java.util.List;
import java.util.Optional;

/**
 * A data-driven state in a layer, with an inline pose, ordered action references and an optional animation clip.
 * The record retains the supplied pose and action lists.
 *
 * @param id the state name within its layer
 * @param durationTicks the configured completion duration in ticks; an absent or negative count disables
 *                      duration-based completion
 * @param pose the inline static pose target
 * @param onEnter ordered action identifiers for entering the state
 * @param onExit ordered action identifiers for leaving the state
 * @param onUpdate ordered action identifiers for updates while the state is active
 * @param clip optional clip reference resolved when the state machine is built
 */
public record StateDefinition(
        String id,
        Optional<Integer> durationTicks,
        PoseDefinition pose,
        List<Id> onEnter,
        List<Id> onExit,
        List<Id> onUpdate,
        Optional<ClipDefinition> clip
) {

    /**
     * Reads and writes a state with a required {@code id}.
     * Omitted {@code duration_ticks} and {@code clip} fields are unset, {@code pose} defaults to
     * {@link PoseDefinition#EMPTY}, and {@code on_enter}, {@code on_exit} and {@code on_update}
     * default to empty action lists.
     */
    public static final Codec<StateDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(StateDefinition::id),
            Codec.INT.optionalFieldOf("duration_ticks").forGetter(StateDefinition::durationTicks),
            PoseDefinition.CODEC.optionalFieldOf("pose", PoseDefinition.EMPTY).forGetter(StateDefinition::pose),
            Id.CODEC.listOf().optionalFieldOf("on_enter", List.of()).forGetter(StateDefinition::onEnter),
            Id.CODEC.listOf().optionalFieldOf("on_exit", List.of()).forGetter(StateDefinition::onExit),
            Id.CODEC.listOf().optionalFieldOf("on_update", List.of()).forGetter(StateDefinition::onUpdate),
            ClipDefinition.CODEC.optionalFieldOf("clip").forGetter(StateDefinition::clip)
    ).apply(instance, StateDefinition::new));

    /**
     * A reference to a clip in the state machine's animation registry, with its loop setting.
     *
     * @param id the identifier of the referenced clip
     * @param loop whether the clip repeats while the state is active
     */
    public record ClipDefinition(Id id, boolean loop) {

        private static final Codec<ClipDefinition> OBJECT = RecordCodecBuilder.create(instance -> instance.group(
                Id.CODEC.fieldOf("id").forGetter(ClipDefinition::id),
                Codec.BOOL.optionalFieldOf("loop", false).forGetter(ClipDefinition::loop)
        ).apply(instance, ClipDefinition::new));

        /**
         * Reads either a plain identifier string such as {@code "lattice:fan_on"} or an object with
         * a required {@code id} and an optional {@code loop}. A plain string or omitted {@code loop}
         * selects nonlooping playback.
         * Writes looping references as objects with {@code loop: true} and nonlooping references
         * as qualified identifier strings.
         */
        public static final Codec<ClipDefinition> CODEC = Codec.either(OBJECT, Id.CODEC).xmap(
                either -> either.map(left -> left, id -> new ClipDefinition(id, false)),
                def -> def.loop() ? Either.left(def) : Either.right(def.id())
        );
    }
}
