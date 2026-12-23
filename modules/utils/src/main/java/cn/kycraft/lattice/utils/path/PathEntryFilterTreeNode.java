package cn.kycraft.lattice.utils.path;

import java.util.*;
import java.util.function.Function;

/** A node in the segment-filter tree consumed by {@link PathMatcher}. */
public class PathEntryFilterTreeNode {
    private PathFilter filter;

    private final Map<PathFilter, PathEntryFilterTreeNode> children;

    private boolean isTerminal = false;

    /**
     * Creates a node for one segment filter.
     *
     * @param filter filter tested at this node
     */
    public PathEntryFilterTreeNode(PathFilter filter) {
        this.filter = filter;
        children = new HashMap<>();
    }

    /**
     * Creates a node with an existing terminal state and child map.
     *
     * @param newFilter filter tested at this node
     * @param isTerminal whether this node completes a path
     * @param children child nodes keyed by filter
     */
    public PathEntryFilterTreeNode(PathFilter newFilter, boolean isTerminal, Map<PathFilter, PathEntryFilterTreeNode> children) {
        this.filter = newFilter;
        this.isTerminal = isTerminal;
        this.children = children;
    }

    /**
     * Returns the filter tested at this node.
     *
     * @return this node's filter
     */
    public PathFilter getFilter() {
        return filter;
    }

    /**
     * Adds or replaces a child keyed by its filter.
     *
     * @param child child node to add
     */
    public void addChild(PathEntryFilterTreeNode child) {
        this.children.put(child.filter, child);
    }

    /**
     * Returns the direct child nodes.
     *
     * @return direct child nodes
     */
    public Collection<PathEntryFilterTreeNode> getChildren() {
        return children.values();
    }

    /**
     * Reports whether this node has no children.
     *
     * @return {@code true} when this node has no children
     */
    public boolean isTreeTerminal() {
        return children.isEmpty();
    }

    /**
     * Reports whether this node is marked as a complete filter path.
     *
     * @return {@code true} when this node completes a filter path
     */
    public boolean isMarkedTerminal() {
        return isTerminal;
    }

    /** Marks this node as a complete filter path. */
    public void markTerminal() {
        isTerminal = true;
    }

    /** Removes the complete-path marker from this node. */
    public void unsetTerminal() {
        isTerminal = false;
    }

    /**
     * Replaces every terminal descendant with a new terminal filter.
     *
     * @param terminal filter to append at terminal branches
     */
    public void addTerminal(PathFilter terminal) {
        for (PathEntryFilterTreeNode child : this.children.values()) {
            child.addTerminal(terminal);
        }
        if(isMarkedTerminal() || this.children.isEmpty()){
            this.unsetTerminal();
            PathEntryFilterTreeNode node = new PathEntryFilterTreeNode(terminal);
            children.put(terminal, node);
            node.markTerminal();
        }
    }

    /**
     * Applies a replacement function to terminal descendants.
     *
     * @param terminalReplacement maps each terminal filter to its replacement
     */
    public void replaceTerminal(Function<PathFilter, PathFilter> terminalReplacement) {
        Set<PathFilter> nodeRemoval = new HashSet<>();
        Map<PathFilter, PathEntryFilterTreeNode> nodeAdded = new HashMap<>();

        for (Map.Entry<PathFilter, PathEntryFilterTreeNode> entry : this.children.entrySet()) {
            if(entry.getValue().isMarkedTerminal() || entry.getValue().isTreeTerminal()) {
                nodeRemoval.add(entry.getKey());
                PathFilter newFilter = terminalReplacement.apply(entry.getKey());
                nodeAdded.put(newFilter, new PathEntryFilterTreeNode(newFilter, this.isTerminal, new HashMap<>(entry.getValue().children)));
            }
        }

        for (PathFilter pathFilter : nodeRemoval) {
            children.remove(pathFilter);
        }

        children.putAll(nodeAdded);

        for (PathEntryFilterTreeNode child : this.children.values()) {
            child.replaceTerminal(terminalReplacement);
        }
    }

    /**
     * Adds a complete filter sequence below this node.
     *
     * @param filter filter sequence to add
     */
    public void add(PathEntryFilter filter) {
        add(filter, 0);
    }

    /**
     * Adds a filter sequence starting at {@code start}.
     *
     * @param filter filter sequence to add
     * @param start index of the first filter to add
     */
    public void add(PathEntryFilter filter, int start) {
        if(start >= filter.size())
            return;
        PathFilter current = filter.get(start);
        PathEntryFilterTreeNode child = children.computeIfAbsent(current, PathEntryFilterTreeNode::new);
        if(start + 1 == filter.size()) {
            child.markTerminal();
            return;
        }
        child.add(filter, start + 1);
    }
}
