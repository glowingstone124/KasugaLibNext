package cn.kycraft.lattice.registration.data_driven.state;

import net.minecraft.world.level.block.state.properties.Property;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * A block-state property backed by a finite, ordered list of serialized strings.
 * Use {@link StatePropertySet.Builder#stringProperty(String, List, String)} to
 * declare the values and select the block's default.
 */
public final class StringStateProperty extends Property<String> {
    private final List<String> values;

    StringStateProperty(String name, List<String> values) {
        super(name, String.class);
        this.values = List.copyOf(values);
    }

    /**
     * Returns the allowed values in declaration order.
     *
     * @return the unmodifiable list of allowed values
     */
    @Override
    public Collection<String> getPossibleValues() {
        return values;
    }

    /**
     * Returns the value itself as its serialized name.
     *
     * @param value the value to serialize
     * @return the same string
     */
    @Override
    public String getName(String value) {
        return value;
    }

    /**
     * Looks up a value by its exact, case-sensitive serialized name.
     *
     * @param value the serialized name
     * @return the matching value, or an empty optional if the name is absent
     */
    @Override
    public Optional<String> getValue(String value) {
        return values.contains(value) ? Optional.of(value) : Optional.empty();
    }

    /**
     * Compares Minecraft property metadata and the ordered list of allowed values.
     *
     * @param other the object to compare
     * @return whether both properties are equal
     */
    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof StringStateProperty that
                && super.equals(other) && values.equals(that.values);
    }

    /**
     * Computes the property hash from its Minecraft metadata and ordered values.
     *
     * @return the computed hash code
     */
    @Override
    public int generateHashCode() {
        return 31 * super.generateHashCode() + values.hashCode();
    }
}
