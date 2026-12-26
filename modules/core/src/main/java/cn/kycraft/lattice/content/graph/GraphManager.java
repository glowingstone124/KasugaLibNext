package cn.kycraft.lattice.content.graph;

import cn.kycraft.lattice.structure.Pair;
import org.jgrapht.Graph;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.function.Supplier;

/**
 * Maintains keyed graph components, merging them when connected and partitioning them
 * after removals. Subclasses supply compatible graph instances and fresh component keys.
 * @param <K> component key type
 * @param <V> vertex type
 * @param <E> edge type
 */
public abstract class GraphManager<K, V, E> {
    /**
     * Live map of component keys to their current graph objects.
     */
    protected HashMap<K, Graph<V, E>> graphs = new HashMap<>();
    /**
     * Creates an empty graph compatible with the manager's vertices and edges.
     * @return fresh graph for a new or split component
     */
    protected abstract Graph<V, E> createGraph();

    /**
     * Allocates a key for a newly created component.
     * @return key not already assigned to a managed component
     */
    protected abstract K createKey();

    /**
     * Creates a component containing the given vertex under a newly allocated key.
     * @param vertex initial vertex
     * @return allocated component key
     */
    public K createNode(V vertex) {
        return createNode(createKey(), vertex);
    }

    /**
     * Stores a fresh component containing the vertex under the supplied key, replacing any
     * component previously held under that key.
     * @param key key to assign
     * @param vertex initial vertex
     * @return supplied key
     */
    public K createNode(K key, V vertex) {
        Graph<V, E> graph = createGraph();
        this.graphs.put(key, graph);
        graph.addVertex(vertex);
        return key;
    }

    /**
     * Removes a known vertex and recomputes the connected components of its graph.
     * One remaining component retains the original key; further components get new keys.
     * @param vertex vertex to remove; an unknown vertex leaves the map unchanged
     * @throws java.util.NoSuchElementException if removing the final vertex leaves no component to retain
     */
    public void removeNode(V vertex) {
        K key = getGraphIdByNode(vertex);
        if(key == null)
            return;
        Graph<V, E> graph = this.graphs.remove(key);
        if(graph.removeVertex(vertex)){
            propagateSplit(key, (Graph<V, E>) graph);
        }
    }

    private void propagateSplit(K key, Graph<V, E> graph) {
        ArrayDeque<Graph<V,E>> newGraphs = GraphAlgo.split(graph, this::createGraph);
        this.graphs.put(key, newGraphs.pop());
        for (Graph<V, E> newGraph : newGraphs) {
            this.graphs.put(createKey(), newGraph);
        }
    }

    /**
     * Adds an edge between existing vertices. If the endpoints belong to separate components,
     * absorbs the target graph into the source graph and retires the target key.
     * @param source existing source vertex
     * @param target existing target vertex
     * @param edge edge to insert
     */
    public void addConnection(V source, V target, E edge) {
        K sourceKey = getGraphIdByNode(source);
        K targetKey = getGraphIdByNode(target);
        if(sourceKey == targetKey) {
            Graph<V, E> graph = this.graphs.get(sourceKey);
            graph.addEdge(source, target, edge);
        } else {
            Graph<V, E> sourceGraph = this.graphs.get(sourceKey);
            Graph<V, E> targetGraph = this.graphs.get(targetKey);
            for (V v : targetGraph.vertexSet()) {
                sourceGraph.addVertex(v);
            }
            for (E e : targetGraph.edgeSet()) {
                V from = targetGraph.getEdgeSource(e);
                V to = targetGraph.getEdgeTarget(e);
                sourceGraph.addEdge(from, to, e);
            }
            sourceGraph.addEdge(source, target, edge);
            this.graphs.remove(targetKey);
        }
    }

    /**
     * Removes the edge returned by the graph's lookup for the endpoint pair, then recomputes
     * components. One resulting component retains the previous key, and others receive fresh keys.
     * @param vertex source vertex; an unknown source leaves the map unchanged
     * @param target target vertex
     */
    public void removeConnection(V vertex, V target) {
        K graphKey = getGraphIdByNode(vertex);
        if(graphKey == null)
            return;
        Graph<V, E> graph = this.graphs.get(graphKey);
        E edgesToRemove = graph.getEdge(vertex, target);
        graph.removeEdge(edgesToRemove);
        propagateSplit(graphKey, (Graph<V, E>) graph);
    }

    /**
     * Initializes an unknown vertex from its supplied incident connections. Known neighbors
     * are connected through their managed graphs; unknown neighbors are added to the new graph.
     * @param vertex vertex to initialize
     * @param connectionsSupplier lazy source of neighbor/edge pairs, used only for unknown vertices
     */
    public void synchronizeNode(V vertex, Supplier<List<Pair<V, E>>> connectionsSupplier) {
        if(getGraphIdByNode(vertex) != null) {
            return;
        }
        K original = createNode(vertex);
        Graph<V, E> graph = this.graphs.get(original);
        List<Pair<V, E>> connections = connectionsSupplier.get();
        for (Pair<V, E> conn : connections) {
            K connGraphId = getGraphIdByNode(conn.getFirst());
            if(connGraphId != null) {
                this.addConnection(vertex, conn.getFirst(), conn.getSecond());
            } else {
                graph.addVertex(conn.getFirst());
                graph.addEdge(vertex, conn.getFirst(), conn.getSecond());
            }
        }
    }

    /**
     * Scans the managed graphs for a component containing the vertex.
     * @param vertex vertex to find
     * @return a matching component key, or {@code null} when absent
     */
    public K getGraphIdByNode(V vertex) {
        for (K key : this.graphs.keySet()) {
            Graph<V, E> graph = this.graphs.get(key);
            if(graph.containsVertex(vertex)) {
                return key;
            }
        }
        return null;
    }

    /**
     * Looks up the component containing the vertex.
     * @param vertex vertex to find
     * @return live graph object, or {@code null} when the vertex is absent
     */
    public Graph<V, E> getGraphByNode(V vertex) {
        K key = getGraphIdByNode(vertex);
        if(key == null)
            return null;
        return this.graphs.get(key);
    }

    @Override
    public boolean equals(Object obj) {
        if(!(obj instanceof GraphManager<?,?,?> other))
            return false;
        return this.graphs.equals(other.graphs);
    }
}
