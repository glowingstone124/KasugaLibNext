package cn.kycraft.lattice.registration.data_driven.state;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

import java.util.Objects;
import java.util.function.Supplier;

/** Scoped bridge for Block's superclass constructor, which builds the state definition first. */
public final class StatePropertyContext {
    private static final ThreadLocal<StatePropertySet> CURRENT = new ThreadLocal<>();

    private StatePropertyContext() {}

    /**
     * Runs block construction with the given properties on the calling thread. Nested calls
     * and exceptions restore the prior thread-local property set.
     *
     * @param properties validated properties to expose to the constructor
     * @param constructor construction action executed synchronously
     * @param <T> constructed value type
     * @return the result returned by the constructor
     * @throws NullPointerException if either argument is null
     */
    public static <T> T construct(StatePropertySet properties, Supplier<T> constructor) {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(constructor, "constructor");
        StatePropertySet previous = CURRENT.get();
        CURRENT.set(properties);
        try {
            return constructor.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /**
     * Adds the active properties from the block's {@code createBlockStateDefinition} override.
     * Outside a construction scope this leaves the builder unchanged.
     *
     * @param builder Minecraft state-definition builder receiving the properties
     */
    public static void addTo(StateDefinition.Builder<Block, BlockState> builder) {
        StatePropertySet properties = CURRENT.get();
        if (properties != null) properties.addTo(builder);
    }

    /**
     * Applies the scoped defaults after superclass construction and before default-state registration.
     *
     * @param state block state containing the installed properties
     * @return the state with configured defaults, or the input state outside a construction scope
     */
    public static BlockState applyDefaults(BlockState state) {
        StatePropertySet properties = CURRENT.get();
        return properties == null ? state : properties.applyDefaults(state);
    }
}
