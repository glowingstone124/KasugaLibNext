package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Index of typed animation variables shared by the machines that use this registry instance. Java, data-driven definitions and scripts can resolve the same declaration by id. Shared declarations survive per-machine cleanup; inline declarations can be associated with a definition via {@link #registerOwned}.
 */
public final class StateVarRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final Map<Id, StateVar<?>> vars = new ConcurrentHashMap<>();
    private final Set<Id> shared = new HashSet<>();
    /** machineId → the inline var ids that machine's definition registered via {@link #registerOwned}. */
    private final Map<Id, Set<Id>> ownedByMachine = new ConcurrentHashMap<>();

    /**
     * Creates an empty declaration index with its own ownership records.
     */
    public StateVarRegistry() {}

    /**
     * Installs the declaration, replacing any non-shared declaration of the same id. A change to its value class, default or ephemeral flag is logged. Previously recorded ownership of this id is retained.
     * @param <T> variable value type
     * @param var declaration to install
     * @return {@code var}
     * @throws IllegalArgumentException if this id is reserved by a shared declaration
     */
    public synchronized <T> StateVar<T> register(StateVar<T> var) {
        if (shared.contains(var.id())) throw new IllegalArgumentException("State var is registered as shared: " + var.id());
        StateVar<?> previous = vars.put(var.id(), var);
        if (previous != null && !compatible(previous, var)) {
            LOGGER.warn("State var '{}' re-registered with a different type/default; new registration wins", var.id());
        }
        return var;
    }

    /**
     * Reserves an unused id for a declaration that stays installed across {@link #clearForMachine} calls.
     * @param <T> variable value type
     * @param var shared declaration to install
     * @return {@code var}
     * @throws IllegalArgumentException if any declaration already occupies the id
     */
    public synchronized <T> StateVar<T> registerShared(StateVar<T> var) {
        if (vars.putIfAbsent(var.id(), var) != null) throw new IllegalArgumentException("Duplicate state var: " + var.id());
        shared.add(var.id());
        return var;
    }

    /**
     * Installs the declaration as in {@link #register} and records its id for later cleanup by the given machine. Ownership tracks ids, not declaration object identities: replacing that id does not invalidate an existing owner's record.
     * @param <T> variable value type
     * @param var declaration to install
     * @param machineId machine definition that owns this id, or {@code null} to omit the ownership record
     * @return {@code var}
     * @throws IllegalArgumentException if the id is reserved by a shared declaration
     */
    public synchronized <T> StateVar<T> registerOwned(StateVar<T> var, Id machineId) {
        StateVar<T> registered = register(var);
        if (machineId != null) {
            ownedByMachine.computeIfAbsent(machineId, k -> ConcurrentHashMap.newKeySet()).add(var.id());
        }
        return registered;
    }

    /**
     * Compares the three characteristics checked when replacing a declaration: value class, default (by equality), and ephemeral flag.
     * @param a first declaration
     * @param b second declaration
     * @return whether all three characteristics match
     */
    public static boolean compatible(StateVar<?> a, StateVar<?> b) {
        return a.type().equals(b.type())
                && a.defaultValue().equals(b.defaultValue())
                && a.ephemeral() == b.ephemeral();
    }

    /**
     * Looks up the current declaration for an id.
     * @param id variable identifier
     * @return the declaration, or {@code null} when absent
     */
    public StateVar<?> get(Id id) {
        return vars.get(id);
    }

    /**
     * Tests membership in this registry.
     * @param id variable identifier
     * @return whether the id currently has a declaration
     */
    public boolean has(Id id) {
        return vars.containsKey(id);
    }

    /**
     * Exposes the registered identifiers as an unmodifiable live view. Changes to the registry are visible through a previously obtained view.
     * @return live identifier set
     */
    public Set<Id> ids() { return Collections.unmodifiableSet(vars.keySet()); }

    /**
     * Parses an identifier with {@link Id#tryParse(String)} and looks up the resulting key.
     * @param id qualified identifier or bare path
     * @return current declaration, or {@code null} for invalid text or an unregistered id
     */
    public StateVar<?> resolve(String id) {
        Id loc = Id.tryParse(id);
        return loc == null ? null : vars.get(loc);
    }

    /**
     * Removes every declaration, shared reservation and machine ownership record from this registry.
     */
    public synchronized void clear() {
        vars.clear();
        ownedByMachine.clear();
        shared.clear();
    }

    /**
     * Removes the current declarations for this machine's recorded ids. When a record exists, only those ids are consulted. Without a record, cleanup selects all non-shared ids in the machine's namespace whose path starts with the machine path followed by a slash, including matching nested paths.
     * @param machineId definition to invalidate; {@code null} leaves the registry unchanged
     */
    public synchronized void clearForMachine(Id machineId) {
        if (machineId == null) {
            return;
        }
        Set<Id> owned = ownedByMachine.remove(machineId);
        if (owned != null) {
            for (Id varId : owned) {
                vars.remove(varId);
            }
            return;
        }
        // fallback for vars registered without an owner: prefix match (may over-match siblings)
        String namespace = machineId.getNamespace();
        String pathPrefix = machineId.getPath() + "/";
        vars.keySet().removeIf(id -> !shared.contains(id) && id.getNamespace().equals(namespace) && id.getPath().startsWith(pathPrefix));
    }
}
