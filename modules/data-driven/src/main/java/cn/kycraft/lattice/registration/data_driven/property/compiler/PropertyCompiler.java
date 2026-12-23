package cn.kycraft.lattice.registration.data_driven.property.compiler;

import com.google.gson.JsonElement;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** Matches a JSON block-property key and converts its value into a block modifier. */
public class PropertyCompiler {

    /** Predicate used to recognize a property key and value. */
    protected final BiPredicate<String, JsonElement> keyPredicate;
    /** Supplier used to create the matching block-property modifier. */
    protected final BiFunction<String, JsonElement, Function<BlockBehaviour.Properties, BlockBehaviour.Properties>> sup;

    /**
     * Creates a property compiler.
     *
     * @param keyPredicate predicate that recognizes the key and value
     * @param supplier supplier that creates the block modifier
     */
    public PropertyCompiler(BiPredicate<String, JsonElement> keyPredicate, BiFunction<String, JsonElement, Function<BlockBehaviour.Properties, BlockBehaviour.Properties>> supplier) {
        this.keyPredicate = keyPredicate;
        this.sup = supplier;
    }

    /**
     * Tests whether this compiler accepts a key and value.
     *
     * @param key property key
     * @param value JSON property value
     * @return whether the compiler accepts the input
     */
    public boolean valid(String key, JsonElement value) {
        return keyPredicate.test(key, value);
    }

    /**
     * Parses a matching property into a block modifier.
     *
     * @param key property key
     * @param value JSON property value
     * @return modifier, or {@code null} when this compiler does not accept the input
     */
    public @Nullable Function<BlockBehaviour.Properties, BlockBehaviour.Properties> parse(String key, JsonElement value) {
        if (valid(key, value)) { return sup.apply(key, value); }
        return null;
    }

    /**
     * Returns the modifier supplier.
     *
     * @return modifier supplier
     */
    public BiFunction<String, JsonElement, Function<BlockBehaviour.Properties, BlockBehaviour.Properties>> getSupplier() {
        return sup;
    }

    /**
     * Returns the key and value predicate.
     *
     * @return recognition predicate
     */
    public BiPredicate<String, JsonElement> getKeyPredicate() {
        return keyPredicate;
    }
}
