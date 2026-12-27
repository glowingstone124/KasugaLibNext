package cn.kycraft.lattice.uip.ldlib;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Commands are deliberately narrower than the server's tree representation. */
final class SharedWire {
    static final int MAX_TEXT = 2048;

    enum Op { SNAPSHOT, CLICK, TOGGLE, SELECT, FOCUS, EDIT, BLUR, POINTER }

    record Input(int menu, UUID view, long request, int node, Op op, String value, int position)
            implements CustomPacketPayload {
        static final Type<Input> TYPE = new Type<>(id("shared_input"));
        static final StreamCodec<RegistryFriendlyByteBuf, Input> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.menu);
                    buf.writeUUID(msg.view);
                    buf.writeVarLong(msg.request);
                    buf.writeVarInt(msg.node);
                    buf.writeEnum(msg.op);
                    buf.writeUtf(msg.value, MAX_TEXT);
                    buf.writeInt(msg.position);
                },
                buf -> new Input(buf.readVarInt(), buf.readUUID(), buf.readVarLong(), buf.readVarInt(),
                        buf.readEnum(Op.class), buf.readUtf(MAX_TEXT), buf.readInt()));

        @Override public Type<Input> type() { return TYPE; }
    }

    record Frame(int menu, UUID view, CompoundTag body) implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(id("shared_frame"));
        static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.menu);
                    buf.writeUUID(msg.view);
                    buf.writeNbt(msg.body);
                },
                buf -> new Frame(buf.readVarInt(), buf.readUUID(), buf.readNbt()));

        @Override public Type<Frame> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("shared-1").optional()
                .playToServer(Input.TYPE, Input.CODEC, SharedWire::input)
                .playToClient(Frame.TYPE, Frame.CODEC, SharedWire::frame);
    }

    private static void input(Input msg, IPayloadContext context) {
        if (context.player().containerMenu instanceof SharedMenu menu && menu.matches(msg.menu, msg.view)
                && menu.owner != null && menu.stillValid(context.player())) {
            menu.owner.accept(menu, msg);
        }
    }

    private static void frame(Frame msg, IPayloadContext context) {
        if (context.player().containerMenu instanceof SharedMenu menu && menu.matches(msg.menu, msg.view)) {
            menu.receive.accept(msg.body);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(LdLibUiProvider.MOD_ID, path);
    }
}
