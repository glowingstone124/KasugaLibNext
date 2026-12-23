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
     * Constructs one opted-in block. Nested calls and exceptions restore the previous context.
     *
     * @param properties state properties to expose during construction
     * @param constructor block constructor callback
     * @param <T> constructed block type
     * @return constructed block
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
     * Adds the current state properties to a block-state builder.
     *
     * @param builder block-state builder receiving the properties
     */
    public static void addTo(StateDefinition.Builder<Block, BlockState> builder) {
        StatePropertySet properties = CURRENT.get();
        if (properties != null) properties.addTo(builder);
    }

    /**
     * Applies current default values to a block state.
     *
     * @param state state to update
     * @return state with current property defaults
     */
    public static BlockState applyDefaults(BlockState state) {
        StatePropertySet properties = CURRENT.get();
        return properties == null ? state : properties.applyDefaults(state);
    }
}
