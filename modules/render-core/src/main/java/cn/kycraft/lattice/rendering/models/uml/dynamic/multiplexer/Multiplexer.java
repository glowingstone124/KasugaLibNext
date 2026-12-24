package cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A shareable definition of named variants and ordered, guarded transitions. A block type can share one definition while each block instance keeps its own {@link MuxState}. The first matching outgoing transition wins; an owner can render a blend using the state’s source, destination and alpha.
 *
 * <pre>{@code
 * Multiplexer<MyContext, MyVariant> graph = Multiplexer.define(MyVariant::new, builder -> {
 *     MyVariant off = builder.variant("off", v -> { });
 *     MyVariant on = builder.variant("on", v -> { });
 *     builder.transition(off, on, t -> t.when(c -> "true".equals(c.property("powered")))
 *                                      .crossFade(0.2f));
 * });
 * MuxState<MyVariant> state = graph.newState();
 * graph.advance(state, context, deltaSeconds);
 * }</pre>
 *
 * @param <C> context supplied to transition guards
 * @param <V> concrete variant handle type
 */
public final class Multiplexer<C extends Context, V extends Variant<V>> {

    private final List<V> variants;
    private final Map<String, V> variantsById;
    private final List<Transition<C, V>> transitions;
    private final Map<V, List<Transition<C, V>>> transitionsByFrom;
    private final V initial;

    /**
     * Copies both definition lists and indexes outgoing edges by source-node identity in their original order. Name lookup keeps the last node for a repeated identifier; the ordered variant list retains every entry.
     *
     * @param variants declared nodes in order
     * @param transitions directed edges in guard evaluation order
     * @param initial starting node passed to newly created states
     */
    public Multiplexer(List<V> variants, List<Transition<C, V>> transitions, V initial) {
        this.variants = List.copyOf(variants);
        Map<String, V> byId = new LinkedHashMap<>();
        for (V variant : this.variants) {
            byId.put(variant.id(), variant);
        }
        this.variantsById = Map.copyOf(byId);
        this.transitions = List.copyOf(transitions);

        Map<V, List<Transition<C, V>>> byFrom = new IdentityHashMap<>();
        for (Transition<C, V> transition : this.transitions) {
            byFrom.computeIfAbsent(transition.from(), k -> new ArrayList<>()).add(transition);
        }
        this.transitionsByFrom = Collections.unmodifiableMap(byFrom);

        this.initial = initial;
    }

    /**
     * Configures a graph with a fresh builder and returns its completed definition.
     *
     * @param <C> input context type
     * @param <V> variant handle type
     * @param factory supplies the handles for variant declarations
     * @param config declares nodes, edges and optionally the initial node
     * @return configured shared definition
     * @throws IllegalStateException if the configuration declares no variants
     */
    public static <C extends Context, V extends Variant<V>> Multiplexer<C, V> define(
            VariantFactory<V> factory, Consumer<Builder<C, V>> config) {
        Builder<C, V> builder = new Builder<>(factory);
        config.accept(builder);
        return builder.build();
    }

    /**
     * Returns the starting node for states created by this graph.
     *
     * @return configured initial variant
     */
    public V initial() {
        return initial;
    }

    /**
     * Looks up a node by its exact identifier.
     *
     * @param id node identifier
     * @return last declared node with that identifier, or {@code null} for an unknown identifier
     */
    public V variant(String id) {
        return variantsById.get(id);
    }

    /**
     * Returns the ordered node declarations.
     *
     * @return unmodifiable list containing the original variant handles
     */
    public List<V> variants() {
        return variants;
    }

    /**
     * Returns the declared edges in evaluation order.
     *
     * @return unmodifiable list of edges
     */
    public List<Transition<C, V>> transitions() {
        return transitions;
    }

    /**
     * Creates a separate, initially settled state for an owner of this definition.
     *
     * @return fresh state at {@link #initial()}
     */
    public MuxState<V> newState() {
        return new MuxState<>(initial);
    }

    /**
     * Previews the selected destination. During an active fade this returns the existing destination without evaluating guards. Otherwise, it tests outgoing guards in order and returns the first match's destination, falling back to the current node. The graph leaves the supplied state unchanged.
     *
     * @param context input passed to guards
     * @param state owner's current selection and fade progress
     * @return selected node
     */
    public V select(C context, MuxState<V> state) {
        if (state.inTransition()) {
            return state.to();
        }
        List<Transition<C, V>> candidates = transitionsByFrom.get(state.current());
        if (candidates == null) {
            return state.current();
        }
        for (Transition<C, V> transition : candidates) {
            if (transition.guard().test(context)) {
                return transition.to();
            }
        }
        return state.current();
    }

    /**
     * Advances an existing fade by the elapsed time. While it is still active, that fade owns the selection. Once settled, tests outgoing guards in order and takes at most one matching edge. A newly started fade begins at zero elapsed time; its callback sees the updated state immediately.
     *
     * @param state caller-owned state to update
     * @param context input passed to guards
     * @param dt elapsed seconds; use a finite, nonnegative delta for forward playback
     */
    public void advance(MuxState<V> state, C context, float dt) {
        if (state.inTransition()) {
            state.advance(dt);
            if (state.transitionDone()) {
                state.commitTransition();
            } else {
                return;
            }
        }
        List<Transition<C, V>> candidates = transitionsByFrom.get(state.current());
        if (candidates == null) {
            return;
        }
        for (Transition<C, V> transition : candidates) {
            if (!transition.guard().test(context)) {
                continue;
            }
            if (transition.crossFadeSeconds() <= 0f) {
                state.setCurrentInstant(transition.to());
            } else {
                state.startTransition(state.current(), transition.to(), transition.crossFadeSeconds());
            }
            if (transition.onSwitch() != null) {
                transition.onSwitch().accept(state);
            }
            break;
        }
    }

    /**
     * A directed selection edge with an optional cross-fade and switch callback.
     *
     * @param <C> input type for the guard
     * @param <V> variant handle type
     * @param from source handle, matched by identity
     * @param to destination handle
     * @param guard condition for taking the edge; a null condition becomes unconditional
     * @param crossFadeSeconds blending duration in seconds; zero or less switches immediately
     * @param onSwitch optional callback after the state starts the fade or completes an instant switch
     */
    public record Transition<C extends Context, V extends Variant<V>>(
            V from,
            V to,
            Predicate<C> guard,
            float crossFadeSeconds,
            Consumer<MuxState<V>> onSwitch
    ) {

        /**
         * Creates an edge, replacing a null guard with an always-true predicate.
         *
         * @param from source handle
         * @param to destination handle
         * @param guard optional condition
         * @param crossFadeSeconds fade duration in seconds
         * @param onSwitch optional switch callback
         * @throws NullPointerException if either endpoint is null
         */
        public Transition {
            Objects.requireNonNull(from, "transition 'from' required");
            Objects.requireNonNull(to, "transition 'to' required");
            if (guard == null) {
                guard = c -> true;
            }
        }
    }

    //region builder

    /**
     * Collects the node and edge declarations for one definition. If no initial node is selected, building chooses the first declaration.
     *
     * @param <C> guard context type
     * @param <V> variant handle type
     */
    public static final class Builder<C extends Context, V extends Variant<V>> {

        private final VariantFactory<V> factory;
        private final List<V> variants = new ArrayList<>();
        private final List<Transition<C, V>> transitions = new ArrayList<>();
        private V initial;

        Builder(VariantFactory<V> factory) {
            this.factory = Objects.requireNonNull(factory, "variant factory required");
        }

        /**
         * Creates a node using the factory, passes it to the configuration callback, and appends it to the ordered declarations. Use the returned handle for edges.
         *
         * @param id identifier sent to the factory
         * @param config configures the newly supplied node
         * @return the configured handle
         */
        public V variant(String id, Consumer<V> config) {
            V variant = factory.create(id);
            config.accept(variant);
            variants.add(variant);
            return variant;
        }

        /**
         * Appends an edge from one handle to another. Earlier edges from the same source have priority when multiple guards match.
         *
         * @param from source handle
         * @param to destination handle
         * @param config sets the optional guard, fade duration and callback
         * @return this builder
         */
        public Builder<C, V> transition(V from, V to, Consumer<TransitionBuilder<C, V>> config) {
            TransitionBuilder<C, V> builder = new TransitionBuilder<>(from, to);
            config.accept(builder);
            transitions.add(builder.build());
            return this;
        }

        /**
         * Selects the handle used by new states.
         *
         * @param variant desired starting node; a null value selects the first declaration when built
         * @return this builder
         */
        public Builder<C, V> initial(V variant) {
            this.initial = variant;
            return this;
        }

        /**
         * Takes a snapshot of the current declarations and selects the first node if no initial node was specified.
         *
         * @return graph definition built from these nodes and edges
         * @throws IllegalStateException if no variants have been declared
         */
        public Multiplexer<C, V> build() {
            if (variants.isEmpty()) {
                throw new IllegalStateException("multiplexer needs at least one variant");
            }
            if (initial == null) {
                initial = variants.get(0);
            }
            return new Multiplexer<>(variants, transitions, initial);
        }
    }

    /**
     * Configures one edge, initially unconditional and instantaneous.
     *
     * @param <C> guard context type
     * @param <V> variant handle type
     */
    public static final class TransitionBuilder<C extends Context, V extends Variant<V>> {

        private final V from;
        private final V to;
        private Predicate<C> guard = c -> true;
        private float crossFadeSeconds;
        private Consumer<MuxState<V>> onSwitch;

        TransitionBuilder(V from, V to) {
            this.from = from;
            this.to = to;
        }

        /**
         * Replaces the condition evaluated when the source node is current.
         *
         * @param guard predicate to test, or {@code null} for an unconditional edge
         * @return this edge builder
         */
        public TransitionBuilder<C, V> when(Predicate<C> guard) {
            this.guard = guard;
            return this;
        }

        /**
         * Sets the duration of the blend after this edge is selected.
         *
         * @param seconds fade duration; zero or less selects an instant switch
         * @return this edge builder
         */
        public TransitionBuilder<C, V> crossFade(float seconds) {
            this.crossFadeSeconds = seconds;
            return this;
        }

        /**
         * Sets a callback for the moment this edge is taken. A positive fade reports its source and destination at alpha zero; an instant switch reports the new settled node.
         *
         * @param callback consumer of the already updated owner state, or {@code null} to clear it
         * @return this edge builder
         */
        public TransitionBuilder<C, V> onSwitch(Consumer<MuxState<V>> callback) {
            this.onSwitch = callback;
            return this;
        }

        Transition<C, V> build() {
            return new Transition<>(from, to, guard, crossFadeSeconds, onSwitch);
        }
    }

    //endregion
}
