package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.BlendMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.BoneMask;

import java.util.List;
import java.util.Optional;

/**
 * Defines one state graph and its blending settings in an animation state machine.
 * The initial state ID identifies a state in this layer; transition endpoints also refer to this layer's states.
 * The constructor retains the supplied state and transition lists in declaration order.
 *
 * @param id identifier of this layer
 * @param mode how this layer blends with the layers below it
 * @param weight blend weight supplied to the runtime layer
 * @param boneMask optional comma-separated bone names or a wildcard, as read by {@link #resolvedMask()}
 * @param states state definitions in declaration order
 * @param transitions transition definitions in declaration order
 * @param initialState ID of the state selected when the layer starts
 */
public record LayerDefinition(
        String id,
        BlendMode mode,
        float weight,
        Optional<String> boneMask,
        List<StateDefinition> states,
        List<TransitionDefinition> transitions,
        String initialState
) {

    /**
     * Codec for a layer object. The fields {@code id} and {@code initial_state} are required.
     * The optional {@code mode} field accepts {@code base}, {@code additive}, or {@code override}
     * and defaults to {@code base}. The optional {@code weight} defaults to {@code 1.0}.
     * The optional {@code bone_mask} retains its text for {@link #resolvedMask()}; omitted
     * {@code states} and {@code transitions} default to empty lists.
     */
    public static final Codec<LayerDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(LayerDefinition::id),
            BlendMode.CODEC.optionalFieldOf("mode", BlendMode.BASE).forGetter(LayerDefinition::mode),
            Codec.FLOAT.optionalFieldOf("weight", 1f).forGetter(LayerDefinition::weight),
            Codec.STRING.optionalFieldOf("bone_mask").forGetter(LayerDefinition::boneMask),
            StateDefinition.CODEC.listOf().optionalFieldOf("states", List.of()).forGetter(LayerDefinition::states),
            TransitionDefinition.CODEC.listOf().optionalFieldOf("transitions", List.of()).forGetter(LayerDefinition::transitions),
            Codec.STRING.fieldOf("initial_state").forGetter(LayerDefinition::initialState)
    ).apply(instance, LayerDefinition::new));

    /**
     * Parses this definition's mask into the bone channels the layer can affect.
     * An omitted value, blank text, or the exact text {@code *} selects all bones.
     * Otherwise {@link BoneMask#of(String)} splits the value at commas, trims each name,
     * and matches the remaining nonempty names exactly.
     *
     * @return the mask for this layer's bone channels
     */
    public BoneMask resolvedMask() {
        return boneMask.map(BoneMask::of).orElseGet(BoneMask::all);
    }
}
