package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Optional;

/**
 * Declares a typed state variable for an animation state machine.
 * An inline declaration registers a variable under the machine ID and local name, then
 * decodes its default using the registered type. A reference reuses a registered
 * variable's type, default value, and tick scope; a referenced parameter also retains
 * its write and synchronization settings.
 *
 * @param name local name by which this machine addresses the variable
 * @param type {@linkplain cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVarType
 *             registered type token} for an inline variable
 * @param defaultValue raw JSON default for an inline variable, or empty to use its type's default
 * @param reference optional registered variable ID, for example {@code namespace:path}
 * @param ephemeral whether to clear an inline variable's written value at the end of each logic tick
 * @param externalWritable whether the inline parameter accepts external writes
 * @param sync whether the inline parameter participates in FSM state synchronization
 */
public record StateVarDefinition(
        String name,
        String type,
        Optional<JsonElement> defaultValue,
        Optional<String> reference,
        boolean ephemeral,
        boolean externalWritable,
        boolean sync
) {

    /** Carries a raw {@link JsonElement} until the factory decodes it using the variable type's codec. */
    public static final Codec<JsonElement> JSON_ELEMENT = Codec.PASSTHROUGH.comapFlatMap(
            dynamic -> {
                Object value = dynamic.getValue();
                if (value instanceof JsonElement element) {
                    return DataResult.success(element);
                }
                return DataResult.error(() -> "expected a JSON element, got "
                        + (value == null ? "null" : value.getClass()));
            },
            element -> new Dynamic<>(JsonOps.INSTANCE, element)
    );

    /**
     * Codec for a state variable object with a required {@code name}. Optional fields
     * {@code type}, {@code ephemeral}, {@code external_writable}, and {@code sync} default
     * to {@code float}, {@code false}, {@code true}, and {@code false}, respectively.
     * The optional {@code default} carries raw JSON, and {@code reference} names an
     * existing variable in the registry.
     */
    public static final Codec<StateVarDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("name").forGetter(StateVarDefinition::name),
            Codec.STRING.optionalFieldOf("type", "float").forGetter(StateVarDefinition::type),
            JSON_ELEMENT.optionalFieldOf("default").forGetter(StateVarDefinition::defaultValue),
            Codec.STRING.optionalFieldOf("reference").forGetter(StateVarDefinition::reference),
            Codec.BOOL.optionalFieldOf("ephemeral", false).forGetter(StateVarDefinition::ephemeral),
            Codec.BOOL.optionalFieldOf("external_writable", true).forGetter(StateVarDefinition::externalWritable),
            Codec.BOOL.optionalFieldOf("sync", false).forGetter(StateVarDefinition::sync)
    ).apply(instance, StateVarDefinition::new));
}
