package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state;

import com.mojang.serialization.Codec;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import org.joml.Vector3f;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Typed declaration for an animation state value: its id, runtime class, codec, default, optional validator and lifetime. Equality and hashing use only the id, including across subclasses. The typed store checks runtime classes when two declarations address the same stored id.
 * @param <T> variable value type
 */
public class StateVar<T> {

    private final Id id;
    private final Class<T> type;
    private final Codec<T> codec;
    private final T defaultValue;
    private final Predicate<? super T> validator;
    private final boolean ephemeral;

    /** Package-private so {@link ParameterSpec} (same package) can chain a super() call. */
    StateVar(
            Id id,
            Class<T> type,
            Codec<T> codec,
            T defaultValue,
            Predicate<? super T> validator,
            boolean ephemeral
    ) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.defaultValue = Objects.requireNonNull(defaultValue, "defaultValue");
        this.validator = validator;
        this.ephemeral = ephemeral;
        if (!isValid(defaultValue)) {
            throw new IllegalArgumentException(
                    "default value for " + id + " fails its validator: " + defaultValue);
        }
    }

    /**
     * Returns the key used by registries, value stores and equality.
     * @return namespaced variable id
     */
    public Id id() {
        return id;
    }

    /**
     * Provides the runtime value class used to detect same-id declaration collisions in {@link MutableStateMap}.
     * @return declared value class
     */
    public Class<T> type() {
        return type;
    }

    /**
     * Provides the codec for reading and writing values of this declaration.
     * @return value codec
     */
    public Codec<T> codec() {
        return codec;
    }

    /**
     * Exposes the optional predicate applied by {@link #isValid} after its non-null check.
     * @return the configured predicate, or {@code null} when no extra rule is configured
     */
    public Predicate<? super T> validator() {
        return validator;
    }

    /**
     * Returns the stored default reference. Use {@link #copyOfDefault()} for the vector-copy behavior used on absent reads.
     * @return the non-null default as supplied
     */
    public T defaultValue() {
        return defaultValue;
    }

    /**
     * Copies a {@link Vector3f} default into a new vector on each call; other value types retain their supplied default reference.
     * @return default used when the variable has no explicit value
     */
    @SuppressWarnings("unchecked")
    public T copyOfDefault() {
        if (defaultValue instanceof Vector3f v) {
            return (T) new Vector3f(v);
        }
        return defaultValue;
    }

    /**
     * Indicates whether an explicit value is removed by {@link MutableStateMap#removeEphemeral()}.
     * @return whether the declaration is tick-scoped
     */
    public boolean ephemeral() {
        return ephemeral;
    }

    /**
     * Checks for a non-null value, then evaluates the optional predicate.
     * @param value value to validate
     * @return whether the value passes both checks
     */
    public boolean isValid(T value) {
        return value != null && (validator == null || validator.test(value));
    }

    /**
     * Tests identity by variable id across {@code StateVar} subclasses.
     * @param o candidate declaration
     * @return whether it is a variable with the same id
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof StateVar<?> that)) {
            return false;
        }
        return id.equals(that.id);
    }

    /**
     * Uses the identifier's hash to match id-based equality.
     * @return the id hash
     */
    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /**
     * Formats a short diagnostic name containing the qualified identifier.
     * @return a {@code StateVar[namespace:path]} description
     */
    @Override
    public String toString() {
        return "StateVar[" + id + "]";
    }

    /**
     * Begins a persistent variable declaration without a default or predicate. Supply a default before building.
     * @param <T> stored value type
     * @param id the variable's namespaced identity
     * @param type runtime class used to check stored declarations for the same id
     * @param codec value serializer
     * @return a new variable builder
     */
    public static <T> Builder<T> builder(Id id, Class<T> type, Codec<T> codec) {
        return new Builder<>(id, type, codec);
    }

    /**
     * Declares a persistent variable with the given default and no extra validation predicate.
     * @param <T> stored value type
     * @param id the variable's namespaced identity
     * @param type runtime class used to check stored declarations for the same id
     * @param codec value serializer
     * @param defaultValue non-null value read when unset
     * @return a new variable declaration
     * @throws NullPointerException if a required argument is null
     */
    public static <T> StateVar<T> of(Id id, Class<T> type, Codec<T> codec, T defaultValue) {
        return builder(id, type, codec).defaultValue(defaultValue).build();
    }

    /**
     * Declares a one-tick boolean trigger. Its default is false; ephemeral cleanup removes its explicit value.
     * @param id the variable's namespaced identity
     * @return a new ephemeral boolean declaration
     */
    public static StateVar<Boolean> trigger(Id id) {
        return builder(id, Boolean.class, Codec.BOOL).defaultValue(Boolean.FALSE).ephemeral().build();
    }

    /**
     * Collects a typed variable's default, optional predicate and lifetime before validation at {@link #build()}.
     * @param <T> variable value type
     */
    public static final class Builder<T> {

        private final Id id;
        private final Class<T> type;
        private final Codec<T> codec;
        private T defaultValue;
        private Predicate<? super T> validator;
        private boolean ephemeral;

        private Builder(Id id, Class<T> type, Codec<T> codec) {
            this.id = id;
            this.type = type;
            this.codec = codec;
        }

        /**
         * Selects the value read when the variable is absent.
         * @param value default reference to validate at build time
         * @return this builder
         */
        public Builder<T> defaultValue(T value) {
            this.defaultValue = value;
            return this;
        }

        /**
         * Sets the predicate used for the default and subsequent checked writes.
         * @param validator acceptance predicate, or {@code null} to accept any non-null value
         * @return this builder
         */
        public Builder<T> validator(Predicate<? super T> validator) {
            this.validator = validator;
            return this;
        }

        /**
         * Marks explicit values for removal during end-of-tick ephemeral cleanup.
         * @return this builder
         */
        public Builder<T> ephemeral() {
            this.ephemeral = true;
            return this;
        }

        /**
         * Validates the default and constructs a declaration with the current settings.
         * @return the new variable
         * @throws NullPointerException if a required declaration field or default is null
         * @throws IllegalArgumentException if the validator rejects the default
         */
        public StateVar<T> build() {
            return new StateVar<>(id, type, codec, defaultValue, validator, ephemeral);
        }
    }
}
