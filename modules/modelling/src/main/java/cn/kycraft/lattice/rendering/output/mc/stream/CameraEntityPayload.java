package cn.kycraft.lattice.rendering.output.mc.stream;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import java.util.UUID;
/**
 * Encoded entity packet routed to one isolated camera level.
 *
 * @param camera detached camera id
 * @param epoch camera-stream epoch
 * @param packet encoded entity packet bytes
 */
public record CameraEntityPayload(UUID camera, long epoch, byte[] packet) implements CustomPacketPayload {
    /**
     * Validates an entity packet envelope.
     *
     * @param camera detached camera id
     * @param epoch camera-stream epoch
     * @param packet encoded entity packet bytes
     */
    public CameraEntityPayload { if (epoch < 0 || packet.length == 0 || packet.length > 700_000) throw new IllegalArgumentException("Invalid camera entity packet"); }
    public static final StreamCodec<FriendlyByteBuf, CameraEntityPayload> CODEC = StreamCodec.of(
            (b, p) -> { b.writeUUID(p.camera); b.writeLong(p.epoch); b.writeByteArray(p.packet); },
            b -> new CameraEntityPayload(b.readUUID(), b.readLong(), b.readByteArray(700_000)));
    @Override public Type<CameraEntityPayload> type() { return CameraChunkChannel.ENTITY.getEntry(); }
}
