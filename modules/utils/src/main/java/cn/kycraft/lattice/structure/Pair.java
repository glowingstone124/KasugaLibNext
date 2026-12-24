package cn.kycraft.lattice.structure;

import lombok.Getter;

import java.util.Objects;

/**
 * A simple data structure that contains two elements.
 *
 * @param <K> type of the first element
 * @param <V> type of the second element
 */
@Getter
public class Pair<K, V> {
    K first;
    V second;

    /**
     * Creates a pair from its two elements.
     *
     * @param first the first element
     * @param second the second element
     */
    protected Pair(K first, V second) {
        this.first = first;
        this.second = second;
    }

    /**
     * Creates an immutable pair view over two elements.
     *
     * @param first the first element
     * @param second the second element
     * @param <K> type of the first element
     * @param <V> type of the second element
     * @return a new pair
     */
    public static <K, V> Pair<K, V> of(K first, V second) {
        return new Pair<K, V>(first, second);
    }

    /**
     * Selects one of the two elements.
     *
     * @param isFirst selects the first element when {@code true}, otherwise the second
     * @return the selected element
     */
    public Object get(boolean isFirst) {
        return isFirst ? first : second;
    }

    /**
     * Compares the two slots in order using {@link Objects#equals(Object, Object)}.
     * @param object value to compare with this pair
     * @return true for the same concrete pair class with equal first and second elements
     */
    @Override
    public boolean equals(Object object) {
        if (this == object) return true;
        if (object == null || getClass() != object.getClass()) return false;
        Pair<?, ?> pair = (Pair<?, ?>) object;
        return Objects.equals(first, pair.first) && Objects.equals(second, pair.second);
    }

    /**
     * Computes a hash from the current first and second elements in that order.
     * @return the result of hashing both slots together
     */
    @Override
    public int hashCode() {
        return Objects.hash(first, second);
    }

    /**
     * A mutable pair with independently replaceable elements.
     *
     * @param <K> type of the first element
     * @param <V> type of the second element
     */
    public static class Mutable<K,V> extends Pair<K, V> {
        /**
         * Creates a mutable pair.
         *
         * @param first the initial first element
         * @param second the initial second element
         */
        public Mutable(K first, V second) {
            super(first, second);
        }

        /**
         * Replaces the first element.
         *
         * @param first the new first element
         */
        public void setFirst(K first) {
            this.first = first;
        }

        /**
         * Replaces the second element.
         *
         * @param second the new second element
         */
        public void setSecond(V second) {
            this.second = second;
        }

        /**
         * Creates a mutable boolean pair.
         *
         * @param first the initial first value
         * @param second the initial second value
         * @return a mutable boolean pair
         */
        public static Mutable<Boolean, Boolean> create(boolean first, boolean second) {
            return new Mutable<>(first, second);
        }
    }
}
