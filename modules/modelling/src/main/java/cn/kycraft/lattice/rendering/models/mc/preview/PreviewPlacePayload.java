package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.Lattice;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Client-to-server request to place a preview block at the player's feet or in front of them.
 *
 * @param model resolved model resource id
 * @param displayName human-readable project name stored on the preview block entity
 */
public record PreviewPlacePayload(ResourceLocation model, String displayName) implements CustomPacketPayload {
    /** Payload channel id. */
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "preview_place");
    /** Payload type registered with NeoForge networking. */
    public static final CustomPacketPayload.Type<PreviewPlacePayload> TYPE = new Type<>(ID);
    /** Shared binary codec. */
    public static final StreamCodec<FriendlyByteBuf, PreviewPlacePayload> CODEC =
            StreamCodec.of(PreviewPlacePayload::write, PreviewPlacePayload::read);

    /**
     * Creates a validated placement request.
     *
     * @throws NullPointerException if the model is null
     */
    public PreviewPlacePayload {
        Objects.requireNonNull(model, "model");
        displayName = normalizeDisplayName(displayName);
    }

    private static void write(FriendlyByteBuf buffer, PreviewPlacePayload payload) {
        buffer.writeResourceLocation(payload.model);
        buffer.writeUtf(payload.displayName, 128);
    }

    private static PreviewPlacePayload read(FriendlyByteBuf buffer) {
        return new PreviewPlacePayload(buffer.readResourceLocation(), buffer.readUtf(128));
    }

    static String normalizeDisplayName(@Nullable String displayName) {
        if (displayName == null || displayName.isBlank()) {
            return "";
        }
        String trimmed = displayName.trim();
        return trimmed.length() <= 128 ? trimmed : trimmed.substring(0, 128);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
