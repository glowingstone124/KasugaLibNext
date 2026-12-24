package cn.kycraft.lattice.content.graph;

import lombok.Getter;

import java.util.*;

/**
 * Directed-graph traversals for dependency analysis. {@link #dfs} follows outgoing links and records visited-stack back edges. {@link #topologicalSort} interprets neighbors as prerequisites and emits ready nodes first.
 * @param <T> node type
 */
public class GraphCycleDetector<T> {

    /**
     * Supplies outgoing links for cycle scans, or prerequisite nodes for dependency sorting.
     * @param <T> node type
     */
    @FunctionalInterface
    public interface GraphAdapter<T> {
        /**
         * Retrieves the neighboring nodes to visit for this node.
         * @param node node being queried
         * @return outgoing neighbors or prerequisites, according to the chosen traversal
         */
        List<T> getNeighbors(T node);
    }

    /**
     * Cycle paths encountered by a depth-first traversal and the union of their nodes. The generated accessors expose the result collections.
     * @param <T> node type
     */
    @Getter
    public static class CycleResult<T> {
        /**
         * Recorded traversal paths; the closing back edge is implied rather than repeated at the end.
         */
        private final List<List<T>> cycles;
        /**
         * Union computed from the paths at construction time.
         */
        private final Set<T> nodesInCycles;

        /**
         * Copies the outer path list and computes its node union. Inner path lists remain shared with the caller.
         * @param cycles paths identifying the nodes from each back-edge target through its current traversal branch
         */
        public CycleResult(List<List<T>> cycles) {
            this.cycles = new ArrayList<>(cycles);
            this.nodesInCycles = new HashSet<>();
            for (List<T> cycle : cycles) {
                nodesInCycles.addAll(cycle);
            }
        }

        /**
         * Checks whether at least one traversal path was recorded.
         * @return whether the path list is nonempty
         */
        public boolean hasCycle() {
            return !cycles.isEmpty();
        }
    }

    /**
     * Dependency-ordered nodes followed conceptually by a separate set of nodes that could not become ready. The residual set can include nodes downstream of a cycle and nodes waiting on prerequisites outside the supplied input set.
     * @param <T> node type
     */
    public static class TopoResult<T> {
        /** Nodes in topological order (parents before children). */
        @Getter
        private final List<T> sorted;
        private final boolean hasCycle;
        /**
         * Input nodes omitted from the ordered result, including blocked dependents.
         */
        @Getter
        private final Set<T> nodesNotSorted;

        /**
         * Wraps the supplied order in an unmodifiable view, computes the remaining-node set, and records whether that set was nonempty.
         * @param sorted nodes already placed in dependency order
         * @param allNodes original input nodes
         */
        public TopoResult(List<T> sorted, Set<T> allNodes) {
            this.sorted = Collections.unmodifiableList(sorted);
            this.nodesNotSorted = new HashSet<>(allNodes);
            for (T node : sorted) {
                this.nodesNotSorted.remove(node);
            }
            this.hasCycle = !nodesNotSorted.isEmpty();
        }

        /**
         * Reports whether any supplied node remained unplaced when the result was built.
         * @return whether the initial remaining set was nonempty
         */
        public boolean hasCycle() {
            return hasCycle;
        }
    }

    /**
     * Follows outgoing edges with depth-first traversal. A back edge to the current path records the corresponding path suffix, without duplicating its first node at the end. The paths reported follow the traversal order rather than enumerating every possible simple cycle.
     * @param <T> node type
     * @param nodes starting vertices
     * @param adapter outgoing neighbors for each visited vertex
     * @return the detected back-edge paths and their node union
     */
    public static <T> CycleResult<T> dfs(Set<T> nodes, GraphAdapter<T> adapter) {
        List<List<T>> allCycles = new ArrayList<>();
        Set<T> visited = new HashSet<>();
        Set<T> visiting = new HashSet<>();

        for (T node : nodes) {
            if (!visited.contains(node)) {
                dfsVisit(node, adapter, visited, visiting, new ArrayList<>(), allCycles);
            }
        }

        return new CycleResult<>(allCycles);
    }

    private static <T> void dfsVisit(
            T current,
            GraphAdapter<T> adapter,
            Set<T> visited,
            Set<T> visiting,
            List<T> path,
            List<List<T>> allCycles) {
        visiting.add(current);
        path.add(current);

        for (T neighbor : adapter.getNeighbors(current)) {
            if (visiting.contains(neighbor)) {
                // Found a back edge: neighbor is on the current DFS path
                int index = path.indexOf(neighbor);
                if (index != -1) {
                    List<T> cycle = new ArrayList<>(path.subList(index, path.size()));
                    allCycles.add(cycle);
                }
            } else if (!visited.contains(neighbor)) {
                dfsVisit(neighbor, adapter, visited, visiting, path, allCycles);
            }
        }

        visiting.remove(current);
        path.removeLast();
        visited.add(current);
    }

    /**
     * Orders supplied vertices after their prerequisites using Kahn's algorithm. If the adapter returns B for A, B must appear before A. A prerequisite outside {@code nodes} cannot be emitted, so its dependents remain blocked. The order among simultaneously ready vertices is unspecified.
     * @param <T> node type
     * @param nodes vertices eligible for output
     * @param adapter prerequisites for each input node
     * @return ordered vertices and those that never became ready
     */
    public static <T> TopoResult<T> topologicalSort(Set<T> nodes, GraphAdapter<T> adapter) {
        // Build reverse adjacency: for each edge node → neighbor,
        // record that neighbor must come before node.
        Map<T, List<T>> predecessors = new HashMap<>();
        Map<T, Integer> inDegree = new HashMap<>();

        for (T node : nodes) {
            inDegree.putIfAbsent(node, 0);
            List<T> neighbors = adapter.getNeighbors(node);
            for (T neighbor : neighbors) {
                // Edge node → neighbor reversed to neighbor → node
                predecessors.computeIfAbsent(neighbor, k -> new ArrayList<>()).add(node);
                inDegree.merge(node, 1, Integer::sum);
            }
        }

        // Seed the queue with nodes that have no incoming dependencies
        Queue<T> queue = new LinkedList<>();
        for (Map.Entry<T, Integer> entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                queue.add(entry.getKey());
            }
        }

        // Process in topological order
        List<T> sorted = new ArrayList<>();
        while (!queue.isEmpty()) {
            T node = queue.poll();
            sorted.add(node);
            for (T successor : predecessors.getOrDefault(node, List.of())) {
                int remaining = inDegree.merge(successor, -1, Integer::sum);
                if (remaining == 0) {
                    queue.add(successor);
                }
            }
        }

        return new TopoResult<>(sorted, nodes);
    }

    private GraphCycleDetector() {}
}
