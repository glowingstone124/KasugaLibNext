package cn.kycraft.lattice.create.content.train.edge_point;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;

/**
 * Dimension-local index for a device with several independent track targets.
 * Address is a physical cross-section, not a graph UUID. A binding id identifies
 * one particular edit, so a delayed remove cannot detach its replacement.
 * The host saves entries with its world data, independently of loaded chunks.
 *
 * @param <T> binding data identifying an independently removable target
 */
public final class MultiTrackTargetingBehaviour<T extends MultiTrackTargetingBehaviour.Target> {
    /**
     * Identifies a binding and describes whether detaching it also removes its underlying target.
     */
    public interface Target {
        /**
         * Identifies this binding within its owner's group, independent of later edits at the same address.
         *
         * @return the binding identity
         */
        UUID bindingId();
        /**
         * Identifies the dimension-local physical cross-section reserved by this target.
         *
         * @return the address used for owner lookup and conflict checks
         */
        String address();
        /**
         * Controls whether unbinding invokes the caller's removal callback.
         *
         * @return true when this binding owns the underlying target
         */
        boolean owned();
    }

    private final Map<BlockPos, LinkedHashMap<UUID, T>> groups = new LinkedHashMap<>();
    private final Map<String, BlockPos> owners = new HashMap<>();
    private final Runnable changed;

    /**
     * Creates an empty index and records the callback fired after each successful bind or unbind.
     *
     * @param changed callback invoked after the index changes
     * @throws NullPointerException if the callback is null
     */
    public MultiTrackTargetingBehaviour(Runnable changed) {
        this.changed = Objects.requireNonNull(changed);
    }

    /**
     * Copies one owner's targets in binding order.
     *
     * @param owner position of the host
     * @return an immutable snapshot, empty when the host has no bindings
     */
    public List<T> targets(BlockPos owner) {
        var group = groups.get(owner);
        return group == null ? List.of() : List.copyOf(group.values());
    }

    /**
     * Copies the positions that currently have target groups.
     *
     * @return an immutable snapshot of owner positions
     */
    public Set<BlockPos> owners() {
        return Set.copyOf(groups.keySet());
    }

    /**
     * Looks up the host reserving a physical address.
     *
     * @param address dimension-local target address
     * @return the owner position, or null for an unbound address
     */
    public BlockPos owner(String address) {
        return owners.get(address);
    }

    /**
     * Reserves an address and stores a binding under an immutable owner position. Calls the change callback after insertion.
     *
     * @param owner position of the binding host
     * @param target binding to register
     * @return false if the address is already reserved or the owner's group already contains this ID
     */
    public boolean bind(BlockPos owner, T target) {
        owner = owner.immutable();
        if (owners.containsKey(target.address())) return false;
        var group = groups.computeIfAbsent(owner, k -> new LinkedHashMap<>());
        if (group.putIfAbsent(target.bindingId(), target) != null) return false;
        owners.put(target.address(), owner);
        changed.run();
        return true;
    }

    /**
     * Removes the matching binding and frees its address. The change callback runs before the owned-target callback.
     *
     * @param owner position of the binding host
     * @param id identity for the particular binding to remove
     * @param removeOwned callback invoked only for an owned target
     * @return true when the matching owner and binding were present
     */
    public boolean unbind(BlockPos owner, UUID id, Consumer<T> removeOwned) {
        var group = groups.get(owner);
        if (group == null) return false;
        var target = group.remove(id);
        if (target == null) return false;
        owners.remove(target.address(), owner);
        if (group.isEmpty()) groups.remove(owner);
        changed.run();
        if (target.owned()) removeOwned.accept(target);
        return true;
    }

    /**
     * Unbinds each target in a snapshot of the owner's group in binding order.
     *
     * @param owner host to detach
     * @param removeOwned callback for each owned target removed
     */
    public void detach(BlockPos owner, Consumer<T> removeOwned) {
        for (var target : targets(owner)) unbind(owner, target.bindingId(), removeOwned);
    }
}
