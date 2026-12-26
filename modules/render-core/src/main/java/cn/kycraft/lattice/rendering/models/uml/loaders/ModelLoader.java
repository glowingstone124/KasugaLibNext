package cn.kycraft.lattice.rendering.models.uml.loaders;

import cn.kycraft.lattice.rendering.models.uml.loaders.sources.AllSources;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.Source;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.mesh.MeshData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.VertexData;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteSetData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.AnchorData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonData;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Converts one model-format input into named model outputs, with a material builder and a registry of sided resource sources.
 *
 * @param <InputType> decoded input accepted by this loader
 * @param <OutputIdentifier> identifier used for the load request and its model outputs
 * @param <TextureIdentifier> key used by the material builder for texture lookup
 */
public interface ModelLoader<InputType, OutputIdentifier, TextureIdentifier> {

    /**
     * Builds the model outputs for a load request. The caller obtains each output from the returned mapping.
     *
     * @param identifier key for this request
     * @param input model-format input
     * @return models keyed by output identifier
     */
    Map<OutputIdentifier, Model> load(OutputIdentifier identifier, InputType input);

    /**
     * Provides the builder for this loader’s material and sprite definitions.
     *
     * @return the associated material builder
     */
    MaterialSetBuilder<TextureIdentifier> materialSetBuilder();

    /**
     * Returns the name used to identify this model loader.
     *
     * @return the loader name
     */
    String getName();

    /**
     * Checks whether this loader accepts a prospective model input.
     *
     * @param input value to check before loading
     * @return whether the input is supported
     */
    boolean isValidInput(Object input);

    /**
     * Provides the source-manager groups searched by the default lookup methods. Within a type group, managers are keyed by name.
     *
     * @return source managers grouped by type
     */
    HashMap<SourceType, HashMap<String, SourceManager<?>>> getSidedSources();

    /**
     * Offers a source manager to the loader. Implementations that capture a manager may override this hook; the default leaves existing registrations in place.
     *
     * @param sourceManager manager made available to this loader
     */
    default void setSourceManager(SourceManager<?> sourceManager) {}

    /**
     * Called once before a serial batch of {@link #load} calls starts on a new resource
     * generation. Loaders may invalidate caches derived from resource contents here. Implementations
     * must not close published models, GPU resources, or change source/processor registrations.
     */
    default void beginResourceReload() {}

    /**
     * Looks up the registered {@link Source} object in a named type group and manager. The caller selects the expected source type.
     *
     * @param <T> expected type of the source object
     * @param type source-type name
     * @param sourceManagerName key of the manager in that type group
     * @param sourceName key of the source in that manager
     * @return the registered source object, or {@code null} when no matching entry exists
     */
    @Nullable
    default <T> T getSource(String type, String sourceManagerName, String sourceName) {
        HashMap<SourceType, HashMap<String, SourceManager<?>>> map = getSidedSources();
        for (Map.Entry<SourceType, HashMap<String, SourceManager<?>>> entry : map.entrySet()) {
            if (!entry.getKey().getType().equals(type)) continue;
            SourceManager<?> manager = entry.getValue().get(sourceManagerName);
            if (manager == null || !manager.getSources().containsKey(sourceName)) return null;
            Source<?, ?> source = manager.getSources().get(sourceName);
            if (source == null) return null;
            @SuppressWarnings("unchecked")
            T result = (T) source;
            return result;
        }
        return null;
    }

    /**
     * Reads the first source accepting the identifier within the selected type and manager scope. The source’s
     * {@link java.util.Optional} is returned intact, including an empty result; a lookup without a match returns {@code null}.
     * Use a manager name together with a source name for an exact named lookup. With only a source name, the current
     * cross-manager branch selects sources whose registered name equals the type name.
     *
     * @param <T> type of the source identifier
     * @param <R> requested result type, normally the source’s {@code Optional} type
     * @param sourceType source-type name
     * @param sourceManagerName manager name, or {@code null} to search the managers of that type
     * @param sourceName source name within a selected manager, or {@code null} for the first accepting source
     * @param inputIdentifier identifier passed to the selected source
     * @return the source’s result object, or {@code null} if no matching source accepts the identifier
     */
    @Nullable
    default <T, R> R loadType(@NonNull String sourceType,
                              @Nullable String sourceManagerName,
                              @Nullable String sourceName,
                              @NonNull T inputIdentifier) {
        HashMap<SourceType, HashMap<String, SourceManager<?>>> map = getSidedSources();
        for (Map.Entry<SourceType, HashMap<String, SourceManager<?>>> entry : map.entrySet()) {
            if (!entry.getKey().getType().equals(sourceType)) continue;
            if (sourceManagerName == null) {
                HashMap<String, SourceManager<?>> managers = entry.getValue();
                for (SourceManager<?> manager : managers.values()) {
                    for (Source source : manager.getSources().values()) {
                        if (sourceName == null) {
                            if (!source.isValidInput(inputIdentifier)) continue;
                            @SuppressWarnings("unchecked")
                            R result = (R) source.getInput(inputIdentifier);
                            return result;
                        } else if (source.name().equals(sourceType)) {
                            if (!source.isValidInput(inputIdentifier)) continue;
                            @SuppressWarnings("unchecked")
                            R result = (R) source.getInput(inputIdentifier);
                            return result;
                        }
                    }
                }
            } else {
                SourceManager<?> manager = entry.getValue().get(sourceManagerName);
                if (manager == null) return null;
                if (sourceName == null) {
                    for (Source source : manager.getSources().values()) {
                        if (!source.isValidInput(inputIdentifier)) continue;
                        @SuppressWarnings("unchecked")
                        R result = (R) source.getInput(inputIdentifier);
                        return result;
                    }
                    return null;
                }
                Source source = manager.getSources().get(sourceName);
                if (source == null || !source.isValidInput(inputIdentifier)) return null;
                @SuppressWarnings("unchecked")
                R result = (R) source.getInput(inputIdentifier);
                return result;
            }
        }
        return null;
    }

    /**
     * Reads the first accepting source across the managers of a type. Selection follows the supplied maps’ iteration order.
     *
     * @param <T> identifier type
     * @param <R> requested result type, normally the selected source’s {@code Optional} type
     * @param sourceType source-type name
     * @param inputIdentifier identifier to resolve
     * @return the source’s result object, or {@code null} when no matching source accepts the identifier
     */
    @Nullable
    default <T, R> R loadType(String sourceType, T inputIdentifier) {
        return loadType(sourceType, null, null , inputIdentifier);
    }

    /**
     * Reads the first accepting source in a named manager of a type.
     *
     * @param <T> identifier type
     * @param <R> requested result type, normally the selected source’s {@code Optional} type
     * @param sourceType source-type name
     * @param sourceManagerName manager name
     * @param inputIdentifier identifier to resolve
     * @return the source’s result object, or {@code null} if the named lookup finds no accepting source
     */
    default <T, R> R loadType(String sourceType, String sourceManagerName, T inputIdentifier) {
        return loadType(sourceType, sourceManagerName, null , inputIdentifier);
    }

    /**
     * Resolves a texture identifier for material construction. A material builder may apply a fallback when the implementation returns {@code null}.
     *
     * @param textureIdentifier loader-specific texture key
     * @return the resolved model texture, or {@code null} if unresolved
     */
    Texture loadTexture(Object textureIdentifier);
}
