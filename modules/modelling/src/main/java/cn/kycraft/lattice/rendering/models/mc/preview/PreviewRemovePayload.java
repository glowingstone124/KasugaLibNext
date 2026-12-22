package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.Lattice;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Client-to-server request to remove one preview block.
 *
 * @param pos targeted preview block position, or null to remove the nearest preview block
 * @param radius search radius used when {@code pos} is null or not a preview block
 */
public record PreviewRemovePayload(@Nullable BlockPos pos, int radius) implements CustomPacketPayload {
    /** Payload channel id. */
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "preview_remove");
    /** Payload type registered with NeoForge networking. */
    public static final CustomPacketPayload.Type<PreviewRemovePayload> TYPE = new Type<>(ID);
    /** Shared binary codec. */
    public static final StreamCodec<FriendlyByteBuf, PreviewRemovePayload> CODEC =
            StreamCodec.of(PreviewRemovePayload::write, PreviewRemovePayload::read);

    /**
     * Creates a validated removal request.
     */
    public PreviewRemovePayload {
        pos = pos == null ? null : pos.immutable();
        if (radius <= 0) {
            radius = 16;
        }
    }

    private static void write(FriendlyByteBuf buffer, PreviewRemovePayload payload) {
        buffer.writeBoolean(payload.pos != null);
        if (payload.pos != null) {
            buffer.writeBlockPos(payload.pos);
        }
        buffer.writeVarInt(payload.radius);
    }

    private static PreviewRemovePayload read(FriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBoolean() ? buffer.readBlockPos() : null;
        return new PreviewRemovePayload(pos, buffer.readVarInt());
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
