package cn.kycraft.lattice.rendering.models.uml.loaders.structural;

import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.ModelLoader;
import cn.kycraft.lattice.rendering.models.uml.loaders.SkeletonBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Base for structural model loaders that walk an input with named processors and build
 * models from the accumulated geometry. Register the entry processor as {@code root}.
 * Subclasses choose the output identifiers and may override the loading sequence.
 *
 * @param <InputType> input accepted by the root processor
 * @param <OutputIdentifier> key used for an output model
 * @param <TextureIdentifier> texture key used by this loader's material builder
 */
@Getter
public abstract class Loader<InputType, OutputIdentifier, TextureIdentifier> implements ModelLoader<InputType, OutputIdentifier, TextureIdentifier> {

    private final HashMap<String, Processor<?>> processors;
    private final HashMap<SourceType, HashMap<String, SourceManager<?>>> sidedSource;

    private final List<Vertex> vertices;
    private final List<Mesh> meshes;
    private final SkeletonBuilder bones;
    private final Context context;

    private final String name;

    @Nullable
    @Setter
    private ModelData data;

    @Getter
    private final MaterialSetBuilder<TextureIdentifier> materialSetBuilder;

    /**
     * Creates a loader with empty per-load geometry, context and processor registries.
     * No root processor is installed by this constructor.
     *
     * @param name loader name
     */
    public Loader(String name) {
        this.name = name;
        this.processors = new HashMap<>();
        vertices = new ArrayList<>();
        meshes = new ArrayList<>();
        bones = new SkeletonBuilder();
        this.context = new Context(this);
        this.data = null;
        this.sidedSource = new HashMap<>();
        this.materialSetBuilder = new MaterialSetBuilder<>(this);
    }

    /**
     * Registers or replaces a processor under a name and makes it visible to previously
     * registered layers. A newly registered layer also receives the processors already
     * in the registry.
     *
     * @param <T> input type accepted by the processor
     * @param name lookup key, including {@code root} for the entry point
     * @param processor processor or layer to register
     */
    public <T> void registerProcessor(String name, Processor<T> processor) {
        processors.forEach((k, v) -> {
            if (v instanceof Layer<?>) {
                Layer<?> layer = (Layer<?>) v;
                layer.getNamedProcessors().put(name, processor);
            }
        });
        if (processor instanceof Layer<?> layer) {
            layer.getNamedProcessors().putAll(processors);
        }
        this.processors.put(name, processor);
    }

    /**
     * Walks the input with the registered root, passes a fresh output map to
     * {@link #build}, then clears the per-load state on success. The base implementation
     * does not put a model under the requested identifier itself and does not run its
     * final clear if walking or building throws.
     *
     * @param source requested output key, available to implementations that use it
     * @param input input passed to the root processor
     * @return the map populated by the build step
     * @throws IllegalStateException if no root processor is registered
     */
    public HashMap<OutputIdentifier, Model> load(OutputIdentifier source, InputType input) {
        HashMap<OutputIdentifier, Model> resultMap = new HashMap<>();
        Processor<InputType> processor = (Processor<InputType>) processors.get("root");
        if (processor == null) {
            throw new IllegalStateException("No root processor registered");
        }
        processor.walk(input, context);
        build(resultMap);
        clear();
        return resultMap;
    }

    /**
     * Clears accumulated vertices, meshes, skeleton-builder state and the walk context.
     * The base implementation retains the processors, side-source registrations,
     * model metadata and material builder.
     */
    public void clear() {
        vertices.clear();
        meshes.clear();
        bones.clear();
        context.clear();
    }

    /**
     * Turns the current loader state into models and writes them under implementation-chosen keys.
     *
     * @param resultMap destination for the built models during a normal load
     */
    public abstract void build(HashMap<OutputIdentifier, Model> resultMap);

    /**
     * Exposes the loader's live mapping of source type to named source managers.
     * Changes to it affect the same loader and survive the base {@link #clear()}.
     *
     * @return live side-source mapping
     */
    @Override
    public HashMap<SourceType, HashMap<String, SourceManager<?>>> getSidedSources() {
        return sidedSource;
    }

    /**
     * Returns the material and texture accumulator created for this loader.
     *
     * @return the same material-set builder across calls
     */
    @Override
    public MaterialSetBuilder<TextureIdentifier> materialSetBuilder() {
        return materialSetBuilder;
    }
}
