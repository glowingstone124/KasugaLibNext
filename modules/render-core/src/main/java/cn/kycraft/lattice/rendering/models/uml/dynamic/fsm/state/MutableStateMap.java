package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state;

import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * An id-indexed store of explicit animation values. Reads default through the requested declaration, while stored values retain their references and value class. Writes reject same-id declarations with different classes.
 *
 * <p>To capture state for a checkpoint, {@link #copy()} copies the map entries and ephemeral tracking; referenced values remain shared.
 */
public final class MutableStateMap implements StateMap {

    private record Entry(StateVar<?> var, Object value) {}

    private final Map<Id, Entry> values = new HashMap<>();
    // Keep the common zero/one-trigger tick independent of the number of persistent parameters.
    private Id firstEphemeral;
    private boolean multipleEphemerals;

    /**
     * Creates an empty store. Each key reads its own default until a value is explicitly written.
     */
    public MutableStateMap() {}

    /**
     * Creates an empty state store.
     * @return a new mutable map
     */
    public static MutableStateMap create() {
        return new MutableStateMap();
    }

    /**
     * Returns a stored reference, or delegates to {@link StateVar#copyOfDefault()} for an absent entry.
     * @param <T> requested value type
     * @param var key whose class is checked against an existing entry
     * @return the stored value or the key's default
     * @throws IllegalStateException if an entry with this id has a different value class
     */
    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(StateVar<? extends T> var) {
        Entry entry = values.get(var.id());
        if (entry == null) {
            return (T) var.copyOfDefault();
        }
        checkType(var, entry);
        return (T) entry.value();
    }

    /**
     * Looks up an explicit entry and checks its declared value class.
     * @param <T> requested value type
     * @param var typed lookup key
     * @return the stored reference, or an empty optional when absent
     * @throws IllegalStateException if an entry with this id has a different value class
     */
    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<T> getOptional(StateVar<? extends T> var) {
        Entry entry = values.get(var.id());
        if (entry == null) {
            return Optional.empty();
        }
        checkType(var, entry);
        return Optional.of((T) entry.value());
    }

    /**
     * Checks the id without reading or type-checking the stored value.
     * @param var key whose id is tested
     * @return whether the id has an explicit entry
     */
    @Override
    public boolean has(StateVar<?> var) {
        return values.containsKey(var.id());
    }

    /**
     * Copies the declarations attached to current explicit entries. Later writes leave this snapshot unchanged.
     * @return an unmodifiable snapshot of stored keys
     */
    @Override
    public Set<StateVar<?>> keySet() {
        Set<StateVar<?>> keys = new HashSet<>();
        for (Entry entry : values.values()) {
            keys.add(entry.var());
        }
        return Collections.unmodifiableSet(keys);
    }

    /**
     * Checks the key's predicate and stores the supplied declaration and value reference under its id. A later write using the same id and class can replace the entry's declaration, including its ephemeral flag.
     * @param <T> value type
     * @param var declaration used to store and track the value
     * @param value value to store
     * @return the supplied value
     * @throws IllegalArgumentException if the value is null or fails validation
     * @throws IllegalStateException if a different value class is already stored under the id
     */
    public <T> T set(StateVar<T> var, T value) {
        if (value == null) {
            throw new IllegalArgumentException("null is not a valid value for state var " + var);
        }
        if (!var.isValid(value)) {
            throw new IllegalArgumentException("value " + value + " rejected by validator for " + var);
        }
        Entry existing = values.get(var.id());
        if (existing != null && existing.var().type() != var.type()) {
            throw new IllegalStateException("state var type collision for " + var.id()
                    + ": already registered as " + existing.var().type().getSimpleName()
                    + ", now set as " + var.type().getSimpleName());
        }
        if (var.ephemeral()) {
            if (firstEphemeral == null) firstEphemeral = var.id();
            else if (!firstEphemeral.equals(var.id())) multipleEphemerals = true;
        }
        values.put(var.id(), new Entry(var, value));
        return value;
    }

    /**
     * Removes the entry by id, restoring default reads. Use the declaration that matches the stored value class: removal itself performs no class check.
     * @param <T> value type of the stored entry
     * @param var key whose id should be removed
     * @return the previous reference, or {@code null} when absent
     */
    @SuppressWarnings("unchecked")
    public <T> T remove(StateVar<T> var) {
        Entry previous = values.remove(var.id());
        return previous != null ? (T) previous.value() : null;
    }

    /**
     * Clears explicit entries whose current declarations are ephemeral. A formerly ephemeral id rewritten with a persistent declaration keeps its current value.
     */
    public void removeEphemeral() {
        if (firstEphemeral == null) return;
        if (multipleEphemerals) {
            values.values().removeIf(entry -> entry.var().ephemeral());
        } else {
            // A later declaration of the same id may have replaced the trigger with a persistent value.
            values.computeIfPresent(firstEphemeral, (id, entry) -> entry.var().ephemeral() ? null : entry);
        }
        firstEphemeral = null;
        multipleEphemerals = false;
    }

    /**
     * Discards all explicit values and ephemeral bookkeeping. Subsequent reads consult each requested declaration's default.
     */
    public void clear() {
        values.clear();
        firstEphemeral = null;
        multipleEphemerals = false;
    }

    /**
     * Copies entries and ephemeral bookkeeping into an independent map. Both maps refer to the same declarations and stored value objects.
     * @return a shallow checkpoint of this map
     */
    public MutableStateMap copy() {
        MutableStateMap clone = new MutableStateMap();
        clone.copyFrom(this);
        return clone;
    }

    /**
     * Replaces this store's entries and ephemeral tracking with those of the source, retaining its declaration and value references. Copying from this store itself preserves its contents.
     * @param source checkpoint to copy
     */
    public void copyFrom(MutableStateMap source) {
        if (this == source) return;
        values.clear();
        values.putAll(source.values);
        firstEphemeral = source.firstEphemeral;
        multipleEphemerals = source.multipleEphemerals;
    }

    private static void checkType(StateVar<?> requested, Entry entry) {
        if (entry.var().type() != requested.type()) {
            throw new IllegalStateException("state var type collision for " + requested.id()
                    + ": stored as " + entry.var().type().getSimpleName()
                    + ", requested as " + requested.type().getSimpleName());
        }
    }
}
