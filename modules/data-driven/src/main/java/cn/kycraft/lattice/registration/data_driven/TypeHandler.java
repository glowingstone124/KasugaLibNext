package cn.kycraft.lattice.registration.data_driven;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.context.BuildContext;
import cn.kycraft.lattice.registration.data_driven.pipeline.DefinitionKey;
import cn.kycraft.lattice.registration.data_driven.pipeline.HandlerCapability;
import cn.kycraft.lattice.registration.data_driven.pipeline.ArtifactPreparationContext;
import cn.kycraft.lattice.registration.data_driven.pipeline.LocatedDefinition;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim;
import cn.kycraft.lattice.registration.data_driven.validation.ValidationContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Extension point for one top-level data-driven content type.
 *
 * <p>Handlers are registered in {@code TypeHandlerRegistry} and run in three phases:
 * groups ({@link #PHASE_GROUPS}), blocks and items ({@link #PHASE_CONTENT}), and embedded
 * definitions such as block entities ({@link #PHASE_EMBEDDED}). A handler parses raw JSON
 * without side effects, optionally validates and declares registry claims, and finally applies
 * the definition to a {@link BuildContext}.</p>
 *
 * <pre>{@code
 * public final class WidgetHandler implements TypeHandler<WidgetDef> {
 *     public String getTypeName() { return "widgets"; }
 *     public int getPhase() { return PHASE_CONTENT; }
 *     public WidgetDef parse(JsonObject json) { ... }
 *     public void apply(WidgetDef definition, BuildContext context) { ... }
 * }
 * }</pre>
 *
 * @param <T> the parsed definition type
 */
public interface TypeHandler<T> {

    /** Construction-phase handler applied first: groups must exist before content attaches to them. */
    int PHASE_GROUPS = 0;

    /** Construction-phase handler applied after groups: blocks and items. */
    int PHASE_CONTENT = 1;

    /** Construction-phase handler applied after its parent blocks: embedded entities (block entities). */
    int PHASE_EMBEDDED = 2;

    /**
     * Returns the top-level JSON field this handler consumes.
     *
     * @return top-level field name such as {@code "blocks"} or {@code "items"}
     */
    String getTypeName();

    /**
     * Parses one JSON object into an immutable or handler-private definition value.
     *
     * @param json parsed JSON object
     * @return parsed definition
     */
    T parse(JsonObject json);

    /**
     * Returns this handler's construction phase.
     *
     * @return phase ordering value
     */
    int getPhase();

    /**
     * Registers the parsed definition into the supplied build context.
     *
     * @param definition parsed definition
     * @param context build context receiving the registration
     */
    void apply(T definition, BuildContext context);

    /**
     * Returns capabilities declared to strict multi-source preparation.
     *
     * @return supported handler capabilities
     */
    default Set<HandlerCapability> capabilities() {
        return Set.of();
    }

    /**
     * Reports whether the handler implements strict preflight validation.
     *
     * @return {@code true} when strict callers may invoke {@link #validate(Object, ValidationContext)}
     */
    default boolean strictValidationImplemented() {
        return false;
    }

    /**
     * Performs side-effect-free validation against the complete prepared definition directory.
     *
     * @param definition parsed definition
     * @param context validation context for the definition
     */
    default void validate(T definition, ValidationContext context) {
    }

    /**
     * Compiles immutable domain artifacts once after all definitions have been selected and checked.
     *
     * @param definitions selected definitions for this handler
     * @param context artifact preparation context
     * @return artifacts keyed by their runtime type
     */
    default Map<Class<?>, ?> prepareArtifacts(
            List<? extends LocatedDefinition<?>> definitions,
            ArtifactPreparationContext context
    ) {
        return Map.of();
    }

    /**
     * Declares every final Minecraft registry entry produced by this definition.
     *
     * @param definition parsed definition
     * @param context validation context used to create claims
     * @return registry claims produced by the definition
     */
    default List<RegistryClaim> claims(T definition, ValidationContext context) {
        return List.of();
    }

    /**
     * Returns the definition that must be applied before this one.
     *
     * @param definition parsed definition
     * @return required parent key, or {@code null} when this definition has no parent
     */
    default DefinitionKey parentDefinition(T definition) {
        return null;
    }

    /**
     * Returns the top-level type containing this embedded definition.
     *
     * @return parent type name, or {@code null} for a top-level handler
     */
    default String getParentTypeName() { return null; }

    /**
     * Key inside a parent entry's object that holds this embedded type's definition, e.g.
     * {@code block_entity} inside a {@code blocks} entry. Only meaningful when
     * {@link #getParentTypeName()} is non-null; diagnostics name it so an author who wrote the type
     * as a top-level field is told exactly where it belongs.
     *
     * @return the embedded key, or {@code null} when this handler is not embedded
     */
    default String getEmbeddedKeyName() { return null; }

    /**
     * Extracts this handler's definitions from one parent definition when
     * {@link #getParentTypeName()} is non-null.
     *
     * <p>Return {@code null} or an empty list when the parent contains no embedded value. Returned
     * objects are passed to {@link #parse(JsonObject)} and then follow this handler's normal
     * validation, identity, and apply lifecycle.</p>
     *
     * @param parentJson one parsed entry belonging to the declared parent type
     * @return the embedded JSON objects, or {@code null} when none are present
     */
    default List<JsonObject> extractEmbedded(JsonObject parentJson) { return null; }

    /**
     * Stable identity of one parsed definition within its own type field, used by the loader to
     * resolve duplicate ids before any registration side effect happens. Two definitions of the same
     * handler that return equal, non-{@code null} identities are duplicates.
     *
     * <p>The default returns {@code null}, meaning "no identity, never deduplicated", so custom
     * handlers (e.g. a generic effect type with no registry id) keep working unchanged.
     *
     * @param modId      the owning mod's id, for ids that carry no namespace of their own
     * @param definition the parsed definition
     * @return the normalized identity, or {@code null} to opt out of duplicate detection
     */
    default String resolveIdentity(String modId, T definition) { return null; }

    /**
     * Policy-aware identity used by the strict multi-source pipeline. Legacy handlers keep their
     * previous behavior unless they opt into the distinction explicitly.
     */
    /**
     * Resolves an identity under the selected duplicate policy.
     *
     * @param modId owning mod id
     * @param definition parsed definition
     * @param strict whether strict identity rules apply
     * @return normalized identity, or {@code null} when duplicate detection is disabled
     */
    default String resolveIdentity(String modId, T definition, boolean strict) {
        return resolveIdentity(modId, definition);
    }
}
