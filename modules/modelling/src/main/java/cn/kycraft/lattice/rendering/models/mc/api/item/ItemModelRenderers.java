package cn.kycraft.lattice.rendering.models.mc.api.item;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Item-side entry of the model system: maps an {@link Item} to a model of the shared pipeline and
 * answers the client's "draw this with your own renderer" question.
 *
 * <h2>How an item gets the pipeline</h2>
 * <ol>
 *     <li>the content registers the model here ({@link #register});</li>
 *     <li>its item model JSON is {@code {"parent": "minecraft:builtin/entity"}}, which vanilla bakes into a
 *     {@code BuiltInModel} with {@code isCustomRenderer() == true};</li>
 *     <li>on {@code RegisterClientExtensionsEvent} the content registers {@link #clientExtensions()} for
 *     that item, so {@code ItemRenderer} calls our {@link ItemModelRenderer#renderByItem}</li>
 * </ol>
 *
 * <p>Registering the model and the client extension is the content's job (its item id is its own); this
 * class only holds the mapping and the shared renderer. The renderer is created lazily on the render
 * thread, so registering mappings before client setup is safe.
 *
 * <p>This path covers GUI, held and dropped item display. It is independent from the world path: the
 * item instance is bound with {@code VANILLA_RENDERER} scheduling so the world pass never draws it.
 */
public final class ItemModelRenderers {

    /**
     * A model reference plus its GUI-only scale multiplier.
     *
     * <p>{@code guiScale} multiplies the standard {@code 0.625} block-item GUI scale. It is applied only
     * in {@link net.minecraft.world.item.ItemDisplayContext#GUI}; hand, ground and fixed displays keep
     * their established sizing.
     *
     * @param model model resource id
     * @param modelName optional model name
     * @param guiScale GUI scale multiplier
     */
    public record Binding(
            ResourceLocation model,
            @Nullable String modelName,
            float guiScale
    ) {
        /**
         * Creates a model reference using the standard GUI scale.
         *
         * @param model resource identifier of the pipeline model
         * @param modelName optional name within that model resource, or {@code null}
         * @throws NullPointerException if {@code model} is null
         */
        public Binding(ResourceLocation model, @Nullable String modelName) {
            this(model, modelName, 1.0f);
        }

        /**
         * Creates a model reference with a GUI-only scale multiplier.
         *
         * @param model resource identifier of the pipeline model
         * @param modelName optional name within that model resource, or {@code null}
         * @param guiScale finite multiplier greater than zero
         * @throws NullPointerException if {@code model} is null
         * @throws IllegalArgumentException if the multiplier is zero, negative or non-finite
         */
        public Binding {
            Objects.requireNonNull(model, "model");
            if (!Float.isFinite(guiScale) || guiScale <= 0.0f) {
                throw new IllegalArgumentException("guiScale must be finite and greater than zero");
            }
        }
    }

    private static final Map<Item, Binding> BINDINGS = new IdentityHashMap<>();
    private static final IClientItemExtensions EXTENSION = new IClientItemExtensions() {
        @Override
        public BlockEntityWithoutLevelRenderer getCustomRenderer() {
            return renderer();
        }
    };

    @Nullable
    private static volatile ItemModelRenderer renderer;

    private ItemModelRenderers() {
    }

    /**
     * Maps an item instance to a pipeline model with the standard GUI scale. Register
     * its client extension during the client extension registration event.
     *
     * @param item Minecraft item instance used as the binding key
     * @param model pipeline model resource identifier
     * @param modelName optional name in the model resource, or {@code null}
     * @throws NullPointerException if the item or model identifier is null
     */
    public static void register(Item item, ResourceLocation model, @Nullable String modelName) {
        register(item, model, modelName, 1.0f);
    }

    /**
     * Associates an item instance with a model and a GUI-only scale. Registering the same
     * item object replaces its registry binding. Hand, ground and fixed display transforms
     * use their normal scale.
     *
     * @param item Minecraft item instance used as the binding key
     * @param model pipeline model resource identifier
     * @param modelName optional name in the model resource, or {@code null}
     * @param guiScale finite positive multiplier for the standard GUI scale
     * @throws NullPointerException if the item or model identifier is null
     * @throws IllegalArgumentException if the GUI multiplier is zero, negative or non-finite
     */
    public static void register(
            Item item,
            ResourceLocation model,
            @Nullable String modelName,
            float guiScale
    ) {
        BINDINGS.put(Objects.requireNonNull(item, "item"), new Binding(model, modelName, guiScale));
    }

    /**
     * Looks up the binding by item identity.
     *
     * @param item Minecraft item instance to query
     * @return its current binding, or {@code null} if no mapping has been registered
     */
    @Nullable
    public static Binding binding(Item item) {
        return BINDINGS.get(item);
    }

    /**
     * Returns a live, unmodifiable view of the item keys. Later registrations are visible
     * through the same view.
     *
     * @return item instances currently mapped to the model pipeline
     */
    public static Set<Item> items() {
        return Collections.unmodifiableSet(BINDINGS.keySet());
    }

    /**
     * Returns the shared extension to register for each mapped item during the client
     * extension event. When Minecraft requests its custom renderer, the extension delegates
     * to {@link #renderer()}.
     *
     * @return the shared item extension
     */
    public static IClientItemExtensions clientExtensions() {
        return EXTENSION;
    }

    /**
     * Gets the renderer shared by all mapped items. Call on the client render thread; the
     * first call constructs it from the current Minecraft client's render services.
     *
     * @return the lazily created shared renderer
     */
    public static ItemModelRenderer renderer() {
        ItemModelRenderer local = renderer;
        if (local == null) {
            synchronized (ItemModelRenderers.class) {
                local = renderer;
                if (local == null) {
                    local = new ItemModelRenderer();
                    renderer = local;
                }
            }
        }
        return local;
    }
}
