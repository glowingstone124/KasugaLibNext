package cn.kycraft.lattice.registration.data_driven.property.compiler;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.Locale;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Property compiler keyed by a case-insensitive resource location. */
public class RLCompiler extends PropertyCompiler {

    /** Resource-location key matched by this compiler. */
    protected final ResourceLocation id;

    /**
     * Creates a resource-location keyed compiler.
     *
     * @param location property key to match
     * @param supplier supplier that creates the block modifier
     */
    public RLCompiler(ResourceLocation location, BiFunction<String, JsonElement, Function<BlockBehaviour.Properties, BlockBehaviour.Properties>> supplier) {
        super((s, element) -> {
            ResourceLocation inputLoc = ResourceLocation.tryParse(s.toLowerCase(Locale.ROOT));
            if (inputLoc == null) {
                throw new IllegalArgumentException("Invalid block property key: " + s);
            }
            return Objects.equals(inputLoc, location);
        }, supplier);
        this.id = location;
    }

    /**
     * Returns the key matched by this compiler.
     *
     * @return property resource location
     */
    public ResourceLocation getId() {
        return id;
    }
}
