package cn.kycraft.lattice.rendering.models.mc.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.mc.dynamic.ClientBlockModelLifetime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.StateMachine;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.VarProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.sync.FsmSyncKey;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.sync.FsmSyncServer;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Base block entity that hosts a data-driven {@link StateMachine}. A thin delegate: all per-host animation
 * orchestration — lazy machine build, client model bind / self-heal, FSM pose-driver plug-in, per-tick drive +
 * GPU flush, and server↔client sync — lives in {@link FsmAnimatedModel}. This class keeps only the block-entity
 * concerns (persistence, ticking entry point, capability surface) and forwards.
 *
 * <p>The BE itself is the {@link StateMachine}'s {@code owner}, so action/condition lambdas recover it via
 * {@code ctx.owner()} (e.g. to read redstone power). Sync contract: the server pushes authoritative state every
 * tick via {@link FsmSyncServer}; the client applies it via {@code FsmSyncClient} on the main thread. Hosts
 * never register into {@code FsmMachines}; definitions are read from the shared definition bucket.
 */
public class AnimationBlockEntity extends BlockEntity implements AnimationHost {

    /** Both sides use the same ticker: {@link FsmAnimatedModel#tick} drives everything. */
    public static final BlockEntityTicker<AnimationBlockEntity> TICKER =
            (level, pos, state, blockEntity) -> {
                if (!level.isClientSide() || ClientBlockModelLifetime.isLoadedHost(blockEntity, level)) {
                    blockEntity.model.tick(level, pos);
                }
            };

    /**
     * Shared server-side FSM sync instance (see {@link FsmSyncServer#GLOBAL} — dedup/heartbeat tables must be
     * global or logout cleanup misses entries).
     */
    public static final FsmSyncServer SYNC_SERVER = FsmSyncServer.GLOBAL;

    private final FsmAnimatedModel model;

    /**
     * Creates an animation host without assigning a machine or model definition.
     *
     * @param type block-entity type registered for this host
     * @param pos block position occupied by the host
     * @param state block state at the host position
     */
    public AnimationBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        this.model = new FsmAnimatedModel(this, worldPosition.asLong(), this::rootTransform,
                null, null, null, this::onMachineBuilt, this::onClientModelBound);
    }

    /**
     * Creates an animation host with its initial machine and model definitions.
     *
     * @param type block-entity type registered for this host
     * @param pos block position occupied by the host
     * @param state block state at the host position
     * @param stateMachineId initial state-machine definition id, or {@code null}
     * @param modelLoc initial model resource id, or {@code null}
     * @param modelName model name within the resource, or {@code null}
     */
    public AnimationBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state,
                                @Nullable Id stateMachineId,
                                @Nullable ResourceLocation modelLoc, @Nullable String modelName) {
        this(type, pos, state);
        // level is null at construction — the wrapper's config methods tolerate that (no live sync key to unbind)
        this.model.stateMachine(stateMachineId, null);
        this.model.model(modelLoc, modelName, null);
    }

    /**
     * Root transform placing the model at this block's position. Centered on x/z (+0.5) to match the
     * framework's block-anchoring convention (models authored centered at the origin, Blockbench default,
     * then sit at the block center rather than the corner).
     */
    private Transform rootTransform() {
        return new Transform()
                .translate(worldPosition.getX() + 0.5f, worldPosition.getY(), worldPosition.getZ() + 0.5f);
    }

    //region AnimationHost

    @Override
    public synchronized StateMachine<?> machine() {
        return model.machine(level);
    }

    //endregion

    //region config + accessors (delegate to the wrapper)

    /**
     * Assigns a machine definition for lazy construction on a later tick.
     *
     * @param id machine definition id, or {@code null} to clear the assignment
     */
    public void stateMachine(@Nullable Id id) {
        model.stateMachine(id, level);
    }

    /**
     * Assigns the model definition and unbinds the previous client binding when necessary.
     *
     * @param loc model resource id, or {@code null} to clear the assignment
     * @param name model name within the resource, or {@code null} when the resource has no named entry
     */
    public void model(@Nullable ResourceLocation loc, @Nullable String name) {
        model.model(loc, name, level);
    }

    /**
     * Enables per-bone collision from the specified data-pack model, including its file extension.
     *
     * @param location collision model resource id, or {@code null} to disable collision
     */
    public void collisionModel(@Nullable ResourceLocation location) {
        model.collisionModel(location);
        if (level != null && !level.isClientSide()) setChanged();
    }

    /**
     * Attaches the per-entity rendering variable provider.
     *
     * @param provider provider forwarded to the animation model, or {@code null} to clear it
     */
    public void setVarProvider(@Nullable VarProvider provider) {
        model.setVarProvider(provider);
    }

    /**
     * Returns the assigned state-machine definition id.
     *
     * @return the assigned id, or {@code null} when no machine is configured
     */
    public @Nullable Id stateMachineId() {
        return model.stateMachineId();
    }

    /**
     * Reports whether the client model is currently bound.
     *
     * @return {@code true} when a client model is bound
     */
    public boolean isModelBound() {
        return model.isModelBound();
    }

    /**
     * Returns the current machine version.
     *
     * @return machine version, or {@code -1} until the machine is built
     */
    public int machineVersion() {
        return model.machineVersion();
    }

    /**
     * Returns the active state name for each animation layer.
     *
     * @return active layer states, or an empty map before the machine is built
     */
    public Map<String, String> activeStates() {
        return model.activeStates();
    }

    /**
     * Returns the unique discriminator used in synchronization keys.
     *
     * @return the block position packed as a long
     */
    public long ownerDiscriminator() {
        return worldPosition.asLong();
    }

    /**
     * Returns the synchronization key for this block entity.
     *
     * @return synchronization key for the current level and machine assignment
     */
    public FsmSyncKey syncKey() {
        return model.syncKey(level);
    }

    //endregion

    //region persistence — only the programmatic ids; the machine itself rebuilds lazily from the definition

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writePersistedIds(tag, model.stateMachineId(), model.modelLoc(), model.modelName());
        if (model.collisionModelLoc() != null) tag.putString("collisionModel", model.collisionModelLoc().toString());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        PersistedIds ids = PersistedIds.read(tag);
        model.stateMachine(ids.stateMachineId(), level);
        model.model(ids.modelLoc(), ids.modelName(), level);
        if (tag.contains("collisionModel")) model.collisionModel(ResourceLocation.tryParse(tag.getString("collisionModel")));
    }

    /**
     * The three programmatic ids persisted to NBT. Runtime state is NOT persisted — the machine rebuilds
     * lazily from the restored definition id.
     *
     * @param stateMachineId state-machine definition id
     * @param modelLoc model resource id
     * @param modelName model name within the resource
     */
    public record PersistedIds(
            @Nullable Id stateMachineId,
            @Nullable ResourceLocation modelLoc,
            @Nullable String modelName
    ) {
        /**
         * Reads the persisted ids from a tag.
         *
         * @param tag tag containing the persisted values
         * @return restored ids, with absent fields represented by {@code null}
         */
        public static PersistedIds read(CompoundTag tag) {
            return new PersistedIds(
                    tag.contains("stateMachine") ? Id.tryParse(tag.getString("stateMachine")) : null,
                    tag.contains("modelLoc") ? ResourceLocation.tryParse(tag.getString("modelLoc")) : null,
                    tag.contains("modelName") ? tag.getString("modelName") : null);
        }
    }

    /**
     * Writes the persisted ids to a tag and omits values that are {@code null}.
     *
     * @param tag tag receiving the persisted values
     * @param stateMachineId state-machine definition id, or {@code null}
     * @param modelLoc model resource id, or {@code null}
     * @param modelName model name within the resource, or {@code null}
     */
    public static void writePersistedIds(CompoundTag tag,
                                         @Nullable Id stateMachineId,
                                         @Nullable ResourceLocation modelLoc,
                                         @Nullable String modelName) {
        if (stateMachineId != null) {
            tag.putString("stateMachine", stateMachineId.toString());
        }
        if (modelLoc != null) {
            tag.putString("modelLoc", modelLoc.toString());
        }
        if (modelName != null) {
            tag.putString("modelName", modelName);
        }
    }

    //endregion

    //region lifecycle

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) ClientBlockModelLifetime.watch(this, level, model::onChunkUnloaded);
        model.onLoad(level);
    }

    @Override
    public void onChunkUnloaded() {
        ClientBlockModelLifetime.forget(this, level);
        model.onChunkUnloaded(level);
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        ClientBlockModelLifetime.forget(this, level);
        model.onRemoved(level);
        super.setRemoved();
    }

    //endregion

    //region extension points

    /**
     * Called once when the machine is first built on either side.
     *
     * @param machine newly built state machine
     */
    protected void onMachineBuilt(StateMachine<?> machine) {
    }

    /**
     * Called whenever a model instance is bound or rebound on the client.
     *
     * @param modelInstance newly bound model instance
     */
    protected void onClientModelBound(ModelInstance modelInstance) {
    }

    //endregion
}
