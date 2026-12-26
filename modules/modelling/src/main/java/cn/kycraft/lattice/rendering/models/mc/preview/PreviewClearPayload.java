package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.Lattice;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-to-server request to remove all preview blocks within a radius of the player.
 *
 * @param radius nonnegative radius in blocks; zero defaults to 32
 */
public record PreviewClearPayload(int radius) implements CustomPacketPayload {
    /** Payload channel id. */
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "preview_clear");
    /** Payload type registered with NeoForge networking. */
    public static final CustomPacketPayload.Type<PreviewClearPayload> TYPE = new Type<>(ID);
    /** Shared binary codec. */
    public static final StreamCodec<FriendlyByteBuf, PreviewClearPayload> CODEC =
            StreamCodec.of(PreviewClearPayload::write, PreviewClearPayload::read);

    /**
     * Creates a validated clear request.
     */
    public PreviewClearPayload {
        if (radius <= 0) {
            radius = 32;
        }
    }

    private static void write(FriendlyByteBuf buffer, PreviewClearPayload payload) {
        buffer.writeVarInt(payload.radius);
    }

    private static PreviewClearPayload read(FriendlyByteBuf buffer) {
        return new PreviewClearPayload(buffer.readVarInt());
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
