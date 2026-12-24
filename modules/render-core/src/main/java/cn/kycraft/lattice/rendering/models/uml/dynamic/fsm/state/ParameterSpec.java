package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state;

import com.mojang.serialization.Codec;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * A typed state declaration with two independent parameter flags: whether an external writer may set it and whether the parameter participates in the sync projection. It shares {@link StateVar}'s id-based identity and value semantics. Declare one with {@link #parameter} or wrap an existing variable with {@link #of(StateVar)}.
 * @param <T> parameter value type
 */
public final class ParameterSpec<T> extends StateVar<T> {

    private final boolean externalWritable;
    private final boolean sync;

    private ParameterSpec(
            Id id,
            Class<T> type,
            Codec<T> codec,
            T defaultValue,
            Predicate<? super T> validator,
            boolean ephemeral,
            boolean externalWritable,
            boolean sync
    ) {
        super(id, type, codec, defaultValue, validator, ephemeral);
        this.externalWritable = externalWritable;
        this.sync = sync;
    }

    /**
     * Reads the external-write policy used by the parameter face. A derived value can still be written through the machine's internal path.
     * @return whether external writes are enabled
     */
    public boolean externalWritable() {
        return externalWritable;
    }

    /**
     * Reads the parameter's opt-in flag for the state-machine sync projection.
     * @return whether this parameter is marked for synchronization
     */
    public boolean sync() {
        return sync;
    }

    /**
     * Wraps a variable as externally writable with synchronization disabled, retaining its original declaration, default reference, predicate and lifetime.
     * @param <T> value type of the original variable
     * @param var declaration to wrap
     * @return a new parameter with the same variable id
     */
    public static <T> ParameterSpec<T> of(StateVar<T> var) {
        return of(var, true, false);
    }

    /**
     * Creates a parameter with the supplied policy flags using the source variable's id, value class, codec, default reference, predicate and lifetime.
     * @param <T> value type of the original variable
     * @param var declaration to wrap
     * @param externalWritable whether external writes are allowed
     * @param sync whether the parameter is included in the sync projection
     * @return a new parameter declaration
     */
    public static <T> ParameterSpec<T> of(StateVar<T> var, boolean externalWritable, boolean sync) {
        Objects.requireNonNull(var, "var");
        return new ParameterSpec<>(
                var.id(), var.type(), var.codec(), var.defaultValue(), var.validator(), var.ephemeral(),
                externalWritable, sync);
    }

    /**
     * Begins a parameter declaration. New builders allow external writes and start with synchronization and ephemeral cleanup disabled.
     * @param <T> stored value type
     * @param id the variable's namespaced identity
     * @param type runtime class used to check stored declarations for the same id
     * @param codec value serializer
     * @return a new parameter builder
     */
    public static <T> Builder<T> parameter(Id id, Class<T> type, Codec<T> codec) {
        return new Builder<>(id, type, codec);
    }

    /**
     * Collects the value declaration and the independent external-write and synchronization policies for a parameter.
     * @param <T> parameter value type
     */
    public static final class Builder<T> {

        private final Id id;
        private final Class<T> type;
        private final Codec<T> codec;
        private T defaultValue;
        private Predicate<? super T> validator;
        private boolean ephemeral;
        private boolean externalWritable = true;
        private boolean sync;

        private Builder(Id id, Class<T> type, Codec<T> codec) {
            this.id = Objects.requireNonNull(id, "id");
            this.type = Objects.requireNonNull(type, "type");
            this.codec = Objects.requireNonNull(codec, "codec");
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
         * Selects whether the machine's external parameter face may write this value.
         * @param externalWritable external-write flag
         * @return this builder
         */
        public Builder<T> externalWritable(boolean externalWritable) {
            this.externalWritable = externalWritable;
            return this;
        }

        /**
         * Selects whether the parameter participates in the sync projection.
         * @param sync inclusion flag
         * @return this builder
         */
        public Builder<T> sync(boolean sync) {
            this.sync = sync;
            return this;
        }

        /**
         * Validates the default and constructs the parameter with both policy flags.
         * @return the new parameter declaration
         * @throws NullPointerException if a required declaration field or default is null
         * @throws IllegalArgumentException if the validator rejects the default
         */
        public ParameterSpec<T> build() {
            return new ParameterSpec<>(id, type, codec, defaultValue, validator, ephemeral,
                    externalWritable, sync);
        }
    }
}