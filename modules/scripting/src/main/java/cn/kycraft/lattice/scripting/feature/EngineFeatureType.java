package cn.kycraft.lattice.scripting.feature;

import java.util.function.Supplier;

/**
 * Factory descriptor for one type of optional engine feature.
 *
 * @param <T> feature type produced by this descriptor
 */
public class EngineFeatureType<T extends EngineFeature> {

    private final Supplier<? extends EngineFeature.Builder<T>> builderFactory;

    /**
     * Creates a feature type descriptor.
     *
     * @param builderFactory creates builders for the feature
     */
    public EngineFeatureType(Supplier<? extends EngineFeature.Builder<T>> builderFactory) {
        this.builderFactory = builderFactory;
    }

    /**
     * Creates a builder for this feature type.
     *
     * @return a new feature builder
     */
    public EngineFeature.Builder<T> builder() {
        return builderFactory.get();
    }

    /**
     * Builds a feature with its default configuration.
     *
     * @return a feature built from a new default builder
     */
    public T build() {
        return builder().build();
    }
}
