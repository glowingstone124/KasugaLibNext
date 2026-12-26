package cn.kycraft.lattice.content.document;

import com.mojang.serialization.Codec;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/**
 * Defines how one registered document component stores, transmits and converts its
 * values. The persistent and network maps use their component-type key to select
 * the appropriate value codec. Conversion of an application value is a separate hook.
 *
 * @param <T> value stored for this component type
 */
public abstract class DocumentComponentType<T> {
    /**
     * Selects the persistent value codec for this component type in the document map.
     *
     * @return codec that reads and writes the stored value
     */
    public abstract Codec<T> codec();

    /**
     * Selects the network value codec after the document map identifies the component type.
     *
     * @return stream codec that encodes and decodes the component's value
     */
    public abstract StreamCodec<? super FriendlyByteBuf, T> networkCodec();

    /**
     * Converts an application-supplied object to the value form used by this component.
     * Accepted inputs and any coercion depend on the concrete type.
     *
     * @param object input supplied by the caller
     * @return typed component value
     * @throws IllegalArgumentException if the implementation rejects the input
     */
    public abstract T convert(Object object) throws IllegalArgumentException;

    /**
     * Converts a typed value back to its application-facing representation. If
     * {@link #convert(Object)} coerces its input, this need not reproduce the original object.
     *
     * @param original typed component value
     * @return representation exposed by this implementation
     * @throws IllegalArgumentException if the implementation rejects the value
     */
    public abstract Object convertBack(T original) throws IllegalArgumentException;

    /**
     * Reports the readability flag chosen by the component implementation. This flag is
     * separate from whether the value has a persistent or network codec.
     *
     * @return this component type's readability flag
     */
    public abstract boolean readable();
}
