package cn.kycraft.lattice.registration.data_driven.context;

import cn.kycraft.lattice.registration.data_driven.pipeline.LocatedDefinition;
import cn.kycraft.lattice.registration.data_driven.pipeline.PreparedArtifacts;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Mutable build-time context shared by {@link cn.kycraft.lattice.registration.data_driven.TypeHandler}s
 * during one registration or reload pass.
 *
 * <p>The context exposes the host mod id, the root registration group, strict-mode state and
 * immutable precompiled artifacts. While a handler applies a definition,
 * {@link #getCurrentDefinition()}, source provenance and JSON pointer are available for
 * diagnostics; {@link #withCurrentDefinition} scopes and restores that state safely.</p>
 */
public class BuildContext {

    private final String modId;
    private final JsonRegistryGroup rootGroup;
    private final boolean strict;
    private final PreparedArtifacts artifacts;
    private final Map<String, Map<String, Object>> metaStore = new LinkedHashMap<>();
    private LocatedDefinition<?> currentDefinition;

    /**
     * Creates a legacy non-strict build context.
     *
     * @param modId host mod id
     * @param rootGroup root registration group
     */
    public BuildContext(String modId, JsonRegistryGroup rootGroup) {
        this(modId, rootGroup, false, PreparedArtifacts.empty());
    }

    /**
     * Creates a build context with an explicit strict-mode flag.
     *
     * @param modId host mod id
     * @param rootGroup root registration group
     * @param strict whether strict validation is active
     */
    public BuildContext(String modId, JsonRegistryGroup rootGroup, boolean strict) {
        this(modId, rootGroup, strict, PreparedArtifacts.empty());
    }

    /**
     * Creates a build context with prepared artifacts.
     *
     * @param modId host mod id
     * @param rootGroup root registration group
     * @param strict whether strict validation is active
     * @param artifacts immutable artifacts prepared for this session
     */
    public BuildContext(
            String modId,
            JsonRegistryGroup rootGroup,
            boolean strict,
            PreparedArtifacts artifacts
    ) {
        this.modId = modId;
        this.rootGroup = rootGroup;
        this.strict = strict;
        this.artifacts = java.util.Objects.requireNonNull(artifacts, "artifacts");
    }

    /**
     * Returns the historical host mod id accessor. Use {@link #getHostModId()} when the distinction
     * from a content source owner matters.
     *
     * @return host mod id
     */
    public String getModId() { return modId; }

    /**
     * Returns the mod id hosting this build, which may differ from a content source owner.
     *
     * @return host mod id
     */
    public String getHostModId() { return modId; }

    /**
     * Returns the root group receiving registrations created by handlers.
     *
     * @return root registration group
     */
    public JsonRegistryGroup getRootGroup() { return rootGroup; }

    /**
     * Returns whether strict preflight and validation are enabled.
     *
     * @return {@code true} when strict mode is enabled
     */
    public boolean isStrict() { return strict; }

    /**
     * Returns the immutable artifacts compiled for this pass.
     *
     * @return prepared artifacts
     */
    public PreparedArtifacts artifacts() {
        return artifacts;
    }

    /**
     * Returns one compiled artifact by type.
     *
     * @param type the artifact class
     * @param <T> the artifact type
     * @return the prepared artifact
     * @throws IllegalArgumentException if the artifact is absent
     */
    public <T> T artifact(Class<T> type) {
        return artifacts.get(type);
    }

    /**
     * Returns the definition currently being applied, if any.
     *
     * @return current definition, or an empty optional outside an apply scope
     */
    public Optional<LocatedDefinition<?>> getCurrentDefinition() {
        return Optional.ofNullable(currentDefinition);
    }

    /**
     * Returns the current content source id, when an apply scope is active.
     *
     * @return source id, or {@code null} outside an apply scope
     */
    @Nullable
    public String getSourceId() {
        return currentDefinition == null ? null : currentDefinition.source().sourceId();
    }

    /**
     * Returns the current content owner id, when an apply scope is active.
     *
     * @return owner id, or {@code null} outside an apply scope
     */
    @Nullable
    public String getOwnerId() {
        return currentDefinition == null ? null : currentDefinition.source().ownerId();
    }

    /**
     * Returns namespaces declared by the current definition source.
     *
     * @return source namespaces, or an empty set outside an apply scope
     */
    public Set<String> getNamespaces() {
        return currentDefinition == null ? Set.of() : currentDefinition.source().namespaces();
    }

    /**
     * Returns the current handler type, when an apply scope is active.
     *
     * @return handler type, or {@code null} outside an apply scope
     */
    @Nullable
    public String getCurrentHandlerType() {
        return currentDefinition == null ? null : currentDefinition.typeName();
    }

    /**
     * Returns the current logical content path, when an apply scope is active.
     *
     * @return logical path, or {@code null} outside an apply scope
     */
    @Nullable
    public String getCurrentLogicalPath() {
        return currentDefinition == null ? null : currentDefinition.logicalPath().value();
    }

    /**
     * Returns the current JSON pointer, when an apply scope is active.
     *
     * @return JSON pointer, or {@code null} outside an apply scope
     */
    @Nullable
    public String getCurrentJsonPointer() {
        return currentDefinition == null ? null : currentDefinition.jsonPointer();
    }

    /**
     * Runs an action while exposing immutable source and definition provenance to the handler.
     *
     * @param definition definition exposed during the action
     * @param action action executed within the definition scope
     * @param <R> action result type
     * @return action result
     */
    public <R> R withCurrentDefinition(LocatedDefinition<?> definition, Supplier<R> action) {
        LocatedDefinition<?> previous = currentDefinition;
        currentDefinition = definition;
        try {
            return action.get();
        } finally {
            currentDefinition = previous;
        }
    }

    /**
     * Stores metadata for one definition id.
     *
     * @param typeName definition type name
     * @param id definition id
     * @param value metadata value
     * @param <T> metadata type
     */
    @SuppressWarnings("unchecked")
    public <T> void putMeta(String typeName, String id, T value) {
        metaStore.computeIfAbsent(typeName, k -> new LinkedHashMap<>()).put(id, value);
    }

    /**
     * Returns metadata previously stored for one definition id.
     *
     * @param typeName definition type name
     * @param id definition id
     * @param <T> metadata type
     * @return stored metadata, or {@code null} when absent
     */
    @SuppressWarnings("unchecked")
    public <T> T getMeta(String typeName, String id) {
        Map<String, Object> map = metaStore.get(typeName);
        return map != null ? (T) map.get(id) : null;
    }
}
