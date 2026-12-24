package cn.kycraft.lattice.registration.minecraft.block.shape;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable explicit selections for one block-state key. Absent slots can be queried using the shared missing marker.
 */
public final class BlockStateShapeBinding {
    private final Map<ShapeSlot, ShapeSelection> selections;

    /**
     * Copies the supplied selections into a read-only enum-keyed map.
     *
     * @param selections slot instructions for this state
     * @throws NullPointerException if the map, any slot or any selection is null
     */
    public BlockStateShapeBinding(Map<ShapeSlot, ShapeSelection> selections) {
        Objects.requireNonNull(selections, "selections");
        EnumMap<ShapeSlot, ShapeSelection> copy = new EnumMap<>(ShapeSlot.class);
        for (Map.Entry<ShapeSlot, ShapeSelection> entry : selections.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "shape slot"),
                    Objects.requireNonNull(entry.getValue(), "shape selection")
            );
        }
        this.selections = Collections.unmodifiableMap(copy);
    }

    /**
     * Looks up one slot and represents an absent entry explicitly.
     *
     * @param slot query to look up
     * @return its selection or {@link ShapeSelection#MISSING}
     * @throws NullPointerException if the slot is null
     */
    public ShapeSelection selection(ShapeSlot slot) {
        return selections.getOrDefault(Objects.requireNonNull(slot, "slot"), ShapeSelection.MISSING);
    }

    /**
     * Returns only the entries supplied at construction.
     *
     * @return unmodifiable map of explicit selections
     */
    public Map<ShapeSlot, ShapeSelection> selections() {
        return selections;
    }
}
