package cn.kycraft.lattice.core.networking.rpc;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.util.Lazy;
import org.jetbrains.annotations.NotNull;

import java.util.function.Supplier;

/**
 * Associates a Minecraft custom-payload type with the codec for one RPC envelope. The wire
 * representation writes the session id as a VarLong followed by the value encoded by the supplied
 * payload codec.
 * @param <T> value carried by this channel's request, response or error envelope
 */
public class IdentifiedRpcPacketType<T> {

    /**
     * Lazy payload-type handle consulted by packets from this instance when Minecraft asks for
     * their channel.
     */
    public Lazy<CustomPacketPayload.Type<Packet>> TYPE;
    /**
     * Lazy composite codec for the correlation id followed by the payload, used by
     * {@link #getCodec()}.
     */
    public Lazy<StreamCodec<FriendlyByteBuf, IdentifiedRpcPacketType<T>.Packet>> codec;

    /**
     * Binds this envelope to a registered payload type and value codec. Their suppliers are
     * resolved independently: the first packet type lookup resolves the former; the first codec lookup
     * builds the envelope codec from the latter.
     * @param type supplier of the Minecraft type for packets from this envelope
     * @param payloadCodec supplier of the codec for the value following the correlation id
     */
    public IdentifiedRpcPacketType(Supplier<CustomPacketPayload.Type<IdentifiedRpcPacketType<T>.Packet>> type, Supplier<StreamCodec<? super FriendlyByteBuf, T>> payloadCodec) {
        this.codec = Lazy.of(()->StreamCodec.composite(
                ByteBufCodecs.VAR_LONG,
                Packet::getId,
                payloadCodec.get(),
                Packet::getValue,
                Packet::new
        ));
        this.TYPE = Lazy.of(type);
    }

    /**
     * Resolves the lazy envelope codec for this packet type. Decoding constructs a packet bound to
     * this same type.
     * @return the composite VarLong-id and value codec
     */
    public StreamCodec<FriendlyByteBuf, Packet> getCodec() {
        return codec.get();
    }

    /**
     * Constructs a packet holding the supplied id and value by reference; encoding happens through
     * the envelope codec.
     * @param id correlation id; supply a non-null value for VarLong encoding
     * @param value value supplied to the channel's payload codec
     * @return the new packet bound to this envelope type
     */
    public Packet wrap(Long id, T value) {
        return new Packet(id, value);
    }

    /**
     * One payload bound to the enclosing envelope type. The same session id correlates requests
     * with their successful or exceptional replies.
     */
    public class Packet implements CustomPacketPayload {
        Long id;
        T value;
        /**
         * Creates a packet with the supplied fields and binds it to this enclosing packet type.
         * @param id correlation id
         * @param value value carried by this packet
         */
        public Packet(Long id, T value) {
            this.id = id;
            this.value = value;
        }

        /**
         * Returns the packet's correlation id.
         * @return the id read from the wire or supplied at construction
         */
        public Long getId() {
            return id;
        }

        /**
         * Returns the payload value, retaining the object supplied by the caller or decoder.
         * @return the request, response or error value
         */
        public T getValue() {
            return value;
        }

        /**
         * Resolves the Minecraft payload type on the enclosing envelope. Resolving the type is
         * independent of building the serialization codec.
         * @return the payload type supplied for this channel
         */
        @Override
        public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE.get();
        }
    }
}
