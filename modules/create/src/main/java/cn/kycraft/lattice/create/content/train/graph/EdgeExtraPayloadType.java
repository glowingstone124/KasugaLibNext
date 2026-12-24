package cn.kycraft.lattice.create.content.train.graph;

import net.minecraft.nbt.CompoundTag;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A pair of construction paths for a track-edge feature: a default value on first access and a restored value from saved NBT.
 *
 * @param <T> payload created or restored by this type
 */
public abstract class EdgeExtraPayloadType<T extends EdgeExtraPayload> {
    abstract T read(CompoundTag tag);
    abstract T create();

    /**
     * Pairs a default-value supplier with an NBT reader for one feature type.
     *
     * @param <T> payload produced by the callbacks
     */
    public static class Builder<T extends EdgeExtraPayload> {
        private final Supplier<T> supplier;
        private final Function<CompoundTag, T> reader;

        /**
         * Keeps the supplied callbacks for use by the built type.
         *
         * @param supplier called when an edge first requests a default payload
         * @param reader called with the saved inner payload compound during edge loading
         */
        public Builder(Supplier<T> supplier, Function<CompoundTag, T> reader) {
            this.supplier = supplier;
            this.reader = reader;
        }

        /**
         * Creates a type that invokes the supplier or reader on each corresponding request. Register this type before storing its payloads on an edge.
         *
         * @return a new type using the provided callbacks
         */
        public EdgeExtraPayloadType<T> build() {
            return new EdgeExtraPayloadType<T>() {
                @Override
                T read(CompoundTag tag) {
                    return reader.apply(tag);
                }

                @Override
                T create() {
                    return supplier.get();
                }
            };
        }
    }
}
