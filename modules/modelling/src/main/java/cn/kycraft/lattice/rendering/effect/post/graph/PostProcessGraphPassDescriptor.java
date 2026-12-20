package cn.kycraft.lattice.rendering.effect.post.graph;

import net.minecraft.resources.ResourceLocation;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Declares one pass and the resources it may access during graph execution.
 * 
 * @param id graph-local pass identifier
 * @param priority ascending order among passes that are ready to run
 * @param reads input targets; reading a managed target adds a dependency on its writer
 * @param writes output targets; at least one output is required
 * @param after graph-local IDs of passes that must run first
 * @param pass callback that executes the pass
 */
public record PostProcessGraphPassDescriptor(
        ResourceLocation id,
        int priority,
        Set<PostProcessGraphTarget> reads,
        Set<PostProcessGraphTarget> writes,
        Set<ResourceLocation> after,
        PostProcessGraphPass pass
) {
    /**
     * Validates the pass and stores immutable copies of the declaration sets.
     * 
     * @param id graph-local pass identifier
     * @param priority ascending order among ready passes
     * @param reads input targets
     * @param writes output targets
     * @param after explicit predecessor pass IDs
     * @param pass callback that executes the pass
     * @throws IllegalArgumentException if there is no output, a target is both read and written,
     *         or the pass names itself as a predecessor
     * @throws NullPointerException if a reference argument or set entry is null
     */
    public PostProcessGraphPassDescriptor {
        Objects.requireNonNull(id, "id");
        reads = immutableCopy(reads, "reads");
        writes = immutableCopy(writes, "writes");
        after = immutableCopy(after, "after");
        Objects.requireNonNull(pass, "pass");
        if (writes.isEmpty()) {
            throw new IllegalArgumentException("Graph pass must declare at least one output: " + id);
        }
        Set<PostProcessGraphTarget> feedback = new LinkedHashSet<>(reads);
        feedback.retainAll(writes);
        if (!feedback.isEmpty()) {
            throw new IllegalArgumentException("Graph pass cannot read and write the same target "
                    + feedback + ": " + id);
        }
        if (after.contains(id)) {
            throw new IllegalArgumentException("Graph pass cannot depend on itself: " + id);
        }
    }

    private static <T> Set<T> immutableCopy(Set<T> values, String name) {
        Objects.requireNonNull(values, name);
        LinkedHashSet<T> copy = new LinkedHashSet<>();
        for (T value : values) copy.add(Objects.requireNonNull(value, name + " contains null"));
        return Collections.unmodifiableSet(copy);
    }

    /**
     * Starts a pass declaration with priority zero and empty input, output, and dependency sets.
     * @param id graph-local pass identifier
     * @param pass callback that executes the pass
     * @return a new builder
     */
    public static Builder builder(ResourceLocation id, PostProcessGraphPass pass) {
        return new Builder(id, pass);
    }

    /**
     * Accumulates distinct input, output, and predecessor declarations before validation.
     */
    public static final class Builder {
        private final ResourceLocation id;
        private final PostProcessGraphPass pass;
        private final Set<PostProcessGraphTarget> reads = new LinkedHashSet<>();
        private final Set<PostProcessGraphTarget> writes = new LinkedHashSet<>();
        private final Set<ResourceLocation> after = new LinkedHashSet<>();
        private int priority;

        private Builder(ResourceLocation id, PostProcessGraphPass pass) {
            this.id = Objects.requireNonNull(id, "id");
            this.pass = Objects.requireNonNull(pass, "pass");
        }

        /**
         * Sets the priority among ready passes; smaller values run first.
         * @param value the scheduling priority
         * @return this builder
         */
        public Builder priority(int value) {
            priority = value;
            return this;
        }

        /**
         * Adds input targets without replacing previous declarations.
         * @param targets the input targets
         * @return this builder
         */
        public Builder reads(PostProcessGraphTarget... targets) {
            addAll(reads, targets, "targets");
            return this;
        }

        /**
         * Declares the active view's main target as an input.
         * @return this builder
         */
        public Builder readsMain() {
            return reads(PostProcessGraphTarget.main());
        }

        /**
         * Adds output targets without replacing previous declarations.
         * @param targets the output targets
         * @return this builder
         */
        public Builder writes(PostProcessGraphTarget... targets) {
            addAll(writes, targets, "targets");
            return this;
        }

        /**
         * Declares the active view's main target as an output.
         * @return this builder
         */
        public Builder writesMain() {
            return writes(PostProcessGraphTarget.main());
        }

        /**
         * Adds explicit predecessor pass IDs without replacing existing dependencies.
         * @param passIds IDs resolved when the containing graph is built
         * @return this builder
         */
        public Builder after(ResourceLocation... passIds) {
            addAll(after, passIds, "passIds");
            return this;
        }

        private static <T> void addAll(Set<T> destination, T[] values, String name) {
            Objects.requireNonNull(values, name);
            for (T value : values) destination.add(Objects.requireNonNull(value, name + " contains null"));
        }

        /**
         * Validates the declaration and snapshots the current builder state.
         * @return the immutable pass descriptor
         * @throws IllegalArgumentException if there is no output, a target is both read and written,
         *         or the pass depends on itself
         */
        public PostProcessGraphPassDescriptor build() {
            return new PostProcessGraphPassDescriptor(id, priority, reads, writes, after, pass);
        }
    }
}
