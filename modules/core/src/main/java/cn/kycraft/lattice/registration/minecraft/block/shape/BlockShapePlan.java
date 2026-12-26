package cn.kycraft.lattice.registration.minecraft.block.shape;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Immutable, sorted collection of state-specific shape bindings for one block. The plan stores host-neutral selections; {@link BlockShapeBindings#install} resolves them for the actual Minecraft block.
 */
public final class BlockShapePlan {
    private static final BlockShapePlan EMPTY = new BlockShapePlan(Map.of());

    private final SortedMap<BlockStateKey, BlockStateShapeBinding> states;

    private BlockShapePlan(Map<BlockStateKey, BlockStateShapeBinding> states) {
        this.states = Collections.unmodifiableSortedMap(new TreeMap<>(states));
    }

    /**
     * Returns the shared plan containing no bound states.
     *
     * @return empty plan
     */
    public static BlockShapePlan empty() {
        return EMPTY;
    }

    /**
     * Starts an independent builder for a block's state selections.
     *
     * @return empty builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the compiled inputs in {@link BlockStateKey} order.
     *
     * @return read-only map of state keys to their bindings
     */
    public Map<BlockStateKey, BlockStateShapeBinding> states() {
        return states;
    }

    /**
     * Tests whether the plan contains any states to install.
     *
     * @return true when the state map is empty
     */
    public boolean isEmpty() {
        return states.isEmpty();
    }

    /**
     * Accumulates at most one binding per state key and snapshots them when built.
     */
    public static final class Builder {
        private final TreeMap<BlockStateKey, BlockStateShapeBinding> states = new TreeMap<>();

        /**
         * Adds a state and its already constructed binding.
         *
         * @param key exact serialized property key
         * @param binding selections for this state
         * @return this builder
         * @throws NullPointerException if either argument is null
         * @throws IllegalArgumentException if the key already has a binding
         */
        public Builder state(BlockStateKey key, BlockStateShapeBinding binding) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(binding, "binding");
            if (states.putIfAbsent(key, binding) != null) {
                throw new IllegalArgumentException("Duplicate block state " + key.values());
            }
            return this;
        }

        /**
         * Copies the slot selections into a binding and adds it to this builder.
         *
         * @param key exact serialized state key
         * @param selections explicit slot selections
         * @return this builder
         * @throws NullPointerException if any required key, map or entry is null
         * @throws IllegalArgumentException if the key already has a binding
         */
        public Builder state(
                BlockStateKey key,
                Map<ShapeSlot, ShapeSelection> selections
        ) {
            return state(key, new BlockStateShapeBinding(selections));
        }

        /**
         * Takes a sorted snapshot of the current state table, returning the shared empty plan when appropriate. Later additions to the builder are independent.
         *
         * @return immutable plan for the accumulated states
         */
        public BlockShapePlan build() {
            if (states.isEmpty()) return EMPTY;
            return new BlockShapePlan(states);
        }
    }
}
