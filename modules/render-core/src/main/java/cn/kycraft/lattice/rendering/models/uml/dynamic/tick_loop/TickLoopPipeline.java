package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Maintains named stages in their execution order and a live read-only view of the corresponding
 * values. Construct the pipeline empty, register or remove stages between evaluations, and iterate
 * {@link #list} during a tick.
 *
 * @param <I> common type of the registered stages
 */
public final class TickLoopPipeline<I> {
    private final Map<String, I> handlers = new HashMap<>();
    private final List<String> orderList = new ArrayList<>();
    private final ArrayList<I> compiled = new ArrayList<>();

    /**
     * Rebuilds the live ordered stage view from registered ids. The insertion, removal and clear
     * operations already call this method.
     */
    public void update() {
        this.compiled.clear();

        for (var id : this.orderList) {
            this.compiled.add(this.handlers.get(id));
        }
    }

    /**
     * Checks whether an id is registered.
     *
     * @param id registration id
     * @return true if a mapping for the id exists
     */
    public boolean contains(String id) {
        return this.handlers.containsKey(id);
    }

    /**
     * Resolves a registered value with a runtime type check.
     *
     * @param <M> expected subtype
     * @param id registration id
     * @param type expected runtime class
     * @return matching value, or null for a missing id or null value
     * @throws IllegalStateException if a present non-null value has a different type
     */
    @SuppressWarnings("unchecked")
    public <M extends I> M get(String id, Class<M> type) {
        I item = this.handlers.get(id);
        if (item == null) return null;
        if (!type.isInstance(item)) {
            throw new IllegalStateException("module '" + id + "' is " + item.getClass().getName()
                    + ", expected " + type.getName());
        }
        return (M) item;
    }

    /**
     * Snapshots the execution order independently of later pipeline edits.
     *
     * @return unmodifiable list of registration ids in order
     */
    public List<String> ids() {
        return List.copyOf(this.orderList);
    }

    /**
     * Counts the current entries in execution order.
     *
     * @return number of ordered entries
     */
    public int size() {
        return this.orderList.size();
    }

    /**
     * Appends a stage. Reusing an existing id removes its previous entry and moves the replacement to
     * the end.
     *
     * @param id stage id
     * @param item stage value
     */
    public void addLast(String id, I item) {
        this.remove(id);
        this.handlers.put(id, item);
        this.orderList.add(id);
        this.update();
    }

    /**
     * Prepends a stage. Reusing an existing id removes its previous entry and moves the replacement to
     * the front.
     *
     * @param id stage id
     * @param item stage value
     */
    public void addFirst(String id, I item) {
        this.remove(id);
        this.handlers.put(id, item);
        this.orderList.add(0, id);
        this.update();
    }

    /**
     * Inserts {@code id} relative to {@code target}: {@code addBefore} places
     * the item at the target's index (pushing the target back), {@code addAfter}
     * one past it. The previous offset arithmetic was off by one and inserted
     * before the element preceding the target.
     */
    private void _insert(String target, String id, int offset, I item) {
        if (!this.handlers.containsKey(target)) {
            throw new IllegalArgumentException("Unknown target: " + target);
        }
        if (this.handlers.containsKey(id)) {
            throw new IllegalArgumentException("Duplicate id: " + id);
        }

        this.handlers.put(id, item);
        this.orderList.add(this.orderList.indexOf(target) + offset, id);
        this.update();
    }

    /**
     * Inserts a new stage immediately before the named anchor. Successive insertions around the same
     * anchor appear in registration order.
     *
     * @param target existing anchor id
     * @param id new stage id
     * @param item stage value
     * @throws IllegalArgumentException if the target is absent or the new id already exists
     */
    public void addBefore(String target, String id, I item) {
        this._insert(target, id, 0, item);
    }

    /**
     * Inserts a new stage immediately after the named anchor. Successive insertions around the same
     * anchor appear in reverse registration order.
     *
     * @param target existing anchor id
     * @param id new stage id
     * @param item stage value
     * @throws IllegalArgumentException if the target is absent or the new id already exists
     */
    public void addAfter(String target, String id, I item) {
        this._insert(target, id, 1, item);
    }

    /**
     * Removes the id and its ordered entry. Removing an absent id preserves all registered entries.
     *
     * @param id stage id to remove
     */
    public void remove(String id) {
        this.handlers.remove(id);
        this.orderList.remove(id);
        this.update();
    }

    /**
     * Returns a read-only view of the compiled execution order. Previously obtained views reflect later
     * edits; iterate while the pipeline is stable.
     *
     * @return live ordered stage values
     */
    public List<I> list() {
        return java.util.Collections.unmodifiableList(this.compiled);
    }

    /**
     * Drops all registrations and empties the live stage view.
     */
    public void clear() {
        this.handlers.clear();
        this.orderList.clear();
        this.update();
    }
}
