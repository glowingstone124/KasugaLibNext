package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyIdentity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxySessionHost;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyAttachToken;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxySession;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Block entity for {@link LivePreviewBlock}. It persists the selected model binding and hosts a
 * regular proxy session driven through {@code ProxyTickers}.
 *
 * <p>Only the model binding and optional presentation fields are persisted; the proxy session,
 * model instance and lighting/particle runtime are client-side runtime state rebuilt from those
 * fields. Updating the model closes the current client session so the next ticker pass creates a
 * fresh visual composition for the new resource.
 */
public class LivePreviewBlockEntity extends BlockEntity implements ProxySessionHost {
    /** The default preview model written by {@code live start}. */
    public static final ResourceLocation DEFAULT_MODEL =
            ResourceLocation.fromNamespaceAndPath("lattice_live", "models/preview.bbmodel");
    /** Default display name for the default preview model. */
    public static final String DEFAULT_DISPLAY_NAME = "preview";
    /** NBT key holding the model resource id. */
    public static final String TAG_MODEL = "model";
    /** NBT key holding the optional display name. */
    public static final String TAG_DISPLAY_NAME = "display_name";
    /** NBT key holding the optional yaw offset in degrees. */
    public static final String TAG_YAW_OFFSET = "yaw_offset";
    /** NBT key holding the optional source tag. */
    public static final String TAG_SOURCE = "source";

    private final ProxyAttachToken attachToken = ProxyAttachToken.random();
    private ResourceLocation model = DEFAULT_MODEL;
    private String displayName = DEFAULT_DISPLAY_NAME;
    private float yawOffset;
    @Nullable
    private String source;
    @Nullable
    private ProxySession<?, ?, ?, ?, ?> proxySession;
    private volatile boolean modelMounted;

    /**
     * Creates a preview block entity with the default preview model binding.
     *
     * @param type registered block entity type
     * @param pos block position in the owning level
     * @param blockState initial block state
     */
    public LivePreviewBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        super(type, pos, blockState);
    }

    /**
     * Creates a preview block entity with an explicit model binding.
     *
     * @param type registered block entity type
     * @param pos block position in the owning level
     * @param blockState initial block state
     * @param model non-null model resource id
     * @param displayName optional human-readable name; null keeps the default
     * @param yawOffset extra yaw rotation in degrees
     * @param source optional diagnostic source tag
     */
    public LivePreviewBlockEntity(
            BlockEntityType<?> type,
            BlockPos pos,
            BlockState blockState,
            ResourceLocation model,
            @Nullable String displayName,
            float yawOffset,
            @Nullable String source
    ) {
        this(type, pos, blockState);
        Objects.requireNonNull(model, "model");
        this.model = model;
        this.displayName = displayName == null || displayName.isBlank()
                ? displayNameFor(model)
                : displayName;
        this.yawOffset = Float.isFinite(yawOffset) ? yawOffset : 0f;
        this.source = source;
    }

    /**
     * Returns the selected model resource id.
     *
     * @return model resource id, never null
     */
    public ResourceLocation model() {
        return model;
    }

    /**
     * Returns the display name stored alongside the model resource id.
     *
     * @return display name, never null
     */
    public String displayName() {
        return displayName;
    }

    /**
     * Returns the configured extra yaw offset.
     *
     * @return yaw offset in degrees
     */
    public float yawOffset() {
        return yawOffset;
    }

    /**
     * Returns the optional diagnostic source tag.
     *
     * @return source tag such as {@code default}, {@code named}, {@code manual}, or null
     */
    public @Nullable String source() {
        return source;
    }

    /**
     * Reports whether the visual model currently has a mounted instance.
     *
     * @return true after the client proxy mounted the selected model
     */
    public boolean isModelMounted() {
        return modelMounted;
    }

    /**
     * Returns the stable instance key used by the model pipeline for this block position.
     *
     * @return model instance identity derived from the owning level and block position
     * @throws NullPointerException if called before the entity is attached to a level
     */
    public ResourceLocation visualIdentity() {
        return ProxyIdentity.ofBlock(Objects.requireNonNull(getLevel(), "level"), getBlockPos()).key();
    }

    /**
     * Updates the model binding. On the client this closes the active proxy session so the next
     * ticker pass rebuilds visuals for the new model; on the server it marks the entity changed
     * and sends a block update to tracking clients.
     *
     * @param model non-null model resource id
     * @param displayName optional display name; null derives one from the resource path
     * @param source optional diagnostic source tag
     */
    public void setModel(ResourceLocation model, @Nullable String displayName, @Nullable String source) {
        Objects.requireNonNull(model, "model");
        String nextName = displayName == null || displayName.isBlank()
                ? displayNameFor(model)
                : displayName;
        boolean changed = !this.model.equals(model)
                || !this.displayName.equals(nextName)
                || !Objects.equals(this.source, source);
        this.model = model;
        this.displayName = nextName;
        this.source = source;
        if (changed) {
            afterBindingChanged();
        }
    }

    /**
     * Updates the model binding with a display name and without a diagnostic source tag.
     *
     * @param model non-null model resource id
     * @param displayName optional display name
     */
    public void setModel(ResourceLocation model, @Nullable String displayName) {
        setModel(model, displayName, source);
    }

    /**
     * Updates only the presentation yaw offset.
     *
     * @param yawOffset finite yaw offset in degrees
     */
    public void setYawOffset(float yawOffset) {
        if (!Float.isFinite(yawOffset)) {
            throw new IllegalArgumentException("yawOffset must be finite");
        }
        boolean changed = this.yawOffset != yawOffset;
        this.yawOffset = yawOffset;
        if (changed) {
            afterBindingChanged();
        }
    }

    void reportModelMounted(boolean mounted) {
        modelMounted = mounted;
    }

    private void afterBindingChanged() {
        if (level == null) {
            return;
        }
        handleBindingChanged(level.isClientSide);
    }

    /**
     * Applies a model binding change to the client visual session or to the server block state.
     *
     * @param clientSide whether the change belongs to a client level
     */
    void handleBindingChanged(boolean clientSide) {
        if (clientSide) {
            closeProxySession();
        } else {
            setChanged();
            if (level != null) {
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString(TAG_MODEL, model.toString());
        tag.putString(TAG_DISPLAY_NAME, displayName);
        if (yawOffset != 0f) {
            tag.putFloat(TAG_YAW_OFFSET, yawOffset);
        }
        if (source != null) {
            tag.putString(TAG_SOURCE, source);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ResourceLocation nextModel = DEFAULT_MODEL;
        if (tag.contains(TAG_MODEL)) {
            ResourceLocation parsed = ResourceLocation.tryParse(tag.getString(TAG_MODEL));
            if (parsed != null) {
                nextModel = parsed;
            }
        }
        String nextName = tag.contains(TAG_DISPLAY_NAME) && !tag.getString(TAG_DISPLAY_NAME).isBlank()
                ? tag.getString(TAG_DISPLAY_NAME)
                : displayNameFor(nextModel);
        float nextYaw = tag.contains(TAG_YAW_OFFSET) && Float.isFinite(tag.getFloat(TAG_YAW_OFFSET))
                ? tag.getFloat(TAG_YAW_OFFSET)
                : 0f;
        String nextSource = tag.contains(TAG_SOURCE) ? tag.getString(TAG_SOURCE) : null;
        boolean changed = !model.equals(nextModel)
                || !displayName.equals(nextName)
                || yawOffset != nextYaw
                || !Objects.equals(source, nextSource);
        model = nextModel;
        displayName = nextName;
        yawOffset = nextYaw;
        source = nextSource;
        if (changed && level != null && level.isClientSide) {
            handleBindingChanged(true);
        }
    }

    @Override
    public @Nullable CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public ProxyAttachToken proxyAttachToken() {
        return attachToken;
    }

    @Override
    public @Nullable ProxySession<?, ?, ?, ?, ?> proxySession() {
        return proxySession;
    }

    @Override
    public void proxySession(@Nullable ProxySession<?, ?, ?, ?, ?> session) {
        if (session != null && proxySession != null && proxySession != session) {
            throw new IllegalStateException("preview block already has a proxy session");
        }
        proxySession = session;
        if (session == null) {
            modelMounted = false;
        }
    }

    @Override
    public void setRemoved() {
        closeProxySession();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        closeProxySession();
        super.onChunkUnloaded();
    }

    private static String displayNameFor(ResourceLocation model) {
        String path = model.getPath();
        int slash = path.lastIndexOf('/');
        String fileName = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        return stem.isBlank() ? DEFAULT_DISPLAY_NAME : stem;
    }
}
