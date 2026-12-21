package cn.kycraft.lattice.create.content.train.edge_point;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;

/**
 * Dimension-local index for a device with several independent track targets.
 * Address is a physical cross-section, not a graph UUID. A binding id identifies
 * one particular edit, so a delayed remove cannot detach its replacement.
 * The host saves entries with its world data, independently of loaded chunks.
 */
public final class MultiTrackTargetingBehaviour<T extends MultiTrackTargetingBehaviour.Target> {
    public interface Target {
        UUID bindingId();
        String address();
        boolean owned();
    }

    private final Map<BlockPos, LinkedHashMap<UUID, T>> groups = new LinkedHashMap<>();
    private final Map<String, BlockPos> owners = new HashMap<>();
    private final Runnable changed;

    public MultiTrackTargetingBehaviour(Runnable changed) {
        this.changed = Objects.requireNonNull(changed);
    }

    public List<T> targets(BlockPos owner) {
        var group = groups.get(owner);
        return group == null ? List.of() : List.copyOf(group.values());
    }

    public Set<BlockPos> owners() {
        return Set.copyOf(groups.keySet());
    }

    public BlockPos owner(String address) {
        return owners.get(address);
    }

    public boolean bind(BlockPos owner, T target) {
        owner = owner.immutable();
        if (owners.containsKey(target.address())) return false;
        var group = groups.computeIfAbsent(owner, k -> new LinkedHashMap<>());
        if (group.putIfAbsent(target.bindingId(), target) != null) return false;
        owners.put(target.address(), owner);
        changed.run();
        return true;
    }

    public boolean unbind(BlockPos owner, UUID id, Consumer<T> removeOwned) {
        var group = groups.get(owner);
        if (group == null) return false;
        var target = group.get(id);
        if (target == null) return false;
        if (target.owned()) removeOwned.accept(target);
        group.remove(id);
        owners.remove(target.address(), owner);
        if (group.isEmpty()) groups.remove(owner);
        changed.run();
        return true;
    }

    public void detach(BlockPos owner, Consumer<T> removeOwned) {
        for (var target : targets(owner)) unbind(owner, target.bindingId(), removeOwned);
    }
}
