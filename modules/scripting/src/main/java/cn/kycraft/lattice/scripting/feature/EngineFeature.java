package cn.kycraft.lattice.scripting.feature;

/** Base type for optional capabilities installed on a script engine. */
public class EngineFeature {

    /** Creates an empty feature base instance. */
    public EngineFeature() {
    }

    /**
     * Builder for a concrete engine feature.
     *
     * @param <T> feature type produced by the builder
     */
    public static abstract class Builder<T extends EngineFeature> {
        /** Creates a feature instance from the builder state. */
        protected Builder() {
        }

        /**
         * Builds the configured feature.
         *
         * @return the configured feature
         */
        public abstract T build();
    }
}
