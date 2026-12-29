package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.buffer.TerrainBufferLease;
import cn.kycraft.lattice.rendering.buffer.TerrainJob;
import cn.kycraft.lattice.rendering.buffer.TerrainPlacement;
import cn.kycraft.lattice.rendering.buffer.TerrainSectionUse;
import cn.kycraft.lattice.rendering.buffer.VertexBufferRetirement;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collector;

@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class SectionBufferAccessMixin implements TerrainPlacement {
    @Shadow @Final private Map<RenderType,VertexBuffer> buffers;
    @Unique private TerrainSectionUse lattice$grid;
    @Unique private volatile boolean lattice$observed;
    @Unique private volatile boolean lattice$hadGlobals;
    @Unique private TerrainPlacement.Token lattice$placement;
    @Unique private volatile TerrainJob lattice$rebuilding;

    @Override
    public TerrainPlacement.Token lattice$placement() {
        if (lattice$placement == null) lattice$placement = new TerrainPlacement.Token();
        return lattice$placement;
    }

    @Inject(method = "setOrigin", at = @At("HEAD"))
    private void lattice$move(CallbackInfo callback) {
        if (lattice$placement == null) return;
        lattice$placement.invalidate();
        lattice$placement = null;
    }

    // The vanilla layer set is tiny and fixed. Preserve both factories, but avoid
    // allocating a hash table and a separate node for every layer of every section.
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Ljava/util/stream/Collectors;toMap(Ljava/util/function/Function;Ljava/util/function/Function;)Ljava/util/stream/Collector;"))
    private Collector<RenderType,?,Map<RenderType,VertexBuffer>> lattice$layers(
            Function<RenderType,RenderType> key, Function<RenderType,VertexBuffer> value,
            Operation<Collector<RenderType,?,Map<RenderType,VertexBuffer>>> vanilla) {
        if (!VertexBufferRetirement.allocateOnUse()) return vanilla.call(key, value);
        return Collector.of(() -> new Object2ObjectArrayMap<>(RenderType.chunkBufferLayers().size()),
                (map, layer) -> {
                    if (map.put(key.apply(layer), value.apply(layer)) != null) {
                        throw new IllegalStateException("Duplicate terrain layer");
                    }
                }, (left, right) -> {
                    left.putAll(right);
                    return left;
                });
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void lattice$created(CallbackInfo callback) {
        lattice$grid = VertexBufferRetirement.currentGrid();
        lattice$observed = !VertexBufferRetirement.allocateOnUse();
    }

    @Inject(method = "createCompileTask", at = @At("HEAD"))
    private void lattice$compiling(CallbackInfoReturnable<?> callback) {
        lattice$activate();
    }

    @Inject(method = "createCompileTask", at = @At("RETURN"))
    private void lattice$beginRebuild(CallbackInfoReturnable<?> callback) {
        lattice$rebuilding = callback.getReturnValue() instanceof TerrainJob task ? task : null;
    }

    // Vanilla cancels old sorts at rebuild start. Until the replacement is
    // published, getCompiled() can still report the old mesh even after its
    // vertex data has been overwritten. A sort in that gap targets the wrong vertices.
    @Inject(method = "resortTransparency", at = @At("HEAD"), cancellable = true)
    private void lattice$waitForVertices(CallbackInfoReturnable<Boolean> callback) {
        TerrainJob job = lattice$rebuilding;
        if (job != null && !job.lattice$cancelled()
                || buffers.get(RenderType.translucent()) instanceof TerrainBufferLease vertices
                && vertices.lattice$awaitingPublication()) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "cancelTasks", at = @At("RETURN"))
    private void lattice$clearRebuild(CallbackInfoReturnable<Boolean> callback) {
        lattice$rebuilding = null;
    }

    // Empty rebuilds can pass their final cancellation check before a world
    // swap and then publish to the next world's (or a disconnected) graph.
    // Serialize only the short publication, never the compile or the upload.
    @WrapMethod(method = "setCompiled")
    private void lattice$publish(SectionRenderDispatcher.CompiledSection result, Operation<Void> original) {
        TerrainSectionUse grid = lattice$grid;
        if (grid == null) {
            original.call(result);
            lattice$published(result);
            return;
        }
        synchronized (grid) {
            if (grid.retired()) return;
            lattice$activate();
            original.call(result);
            lattice$published(result);
        }
    }

    @Unique
    private void lattice$published(SectionRenderDispatcher.CompiledSection result) {
        RenderType layer = RenderType.translucent();
        if (!result.isEmpty(layer) && buffers.get(layer) instanceof TerrainBufferLease vertices) {
            vertices.lattice$publishVertices();
        }
        // The render thread observes the published state before retrying a sort.
        lattice$rebuilding = null;
    }

    // Compute the local difference and post it as one update. Otherwise a
    // cancelled job can change the baseline used by the next occupant.
    @WrapMethod(method = "updateGlobalBlockEntities")
    private void lattice$checkWorld(Collection<BlockEntity> entities, Operation<Void> update) {
        TerrainSectionUse grid = lattice$grid;
        if (grid == null) {
            update.call(entities);
            return;
        }
        // Empty sections dominate the sky. Until a section has ever submitted
        // global entities there is no removal to report, even after a reset.
        if (entities.isEmpty() && !lattice$hadGlobals) return;
        lattice$hadGlobals = true;
        TerrainJob job = TerrainJob.Scope.current();
        grid.updateEntities(() -> {
            if (job == null || !job.lattice$cancelled()) update.call(entities);
        });
    }

    @Inject(method = "setNotDirty", at = @At("HEAD"))
    private void lattice$changed(CallbackInfo callback) {
        lattice$activate();
    }

    @ModifyReturnValue(method = "getBuffer", at = @At("RETURN"))
    private VertexBuffer lattice$expose(VertexBuffer buffer) {
        lattice$activate();
        return buffer;
    }

    @Unique
    private void lattice$activate() {
        TerrainSectionUse grid = lattice$grid;
        if (grid == null || lattice$observed) return;
        synchronized (grid) {
            if (lattice$observed) return;
            if (!grid.activate((SectionRenderDispatcher.RenderSection)(Object)this)) {
                // A worker can first look up a wrapper after releaseAllBuffers.
                // No layer has escaped yet, so this only invalidates zero names.
                buffers.values().forEach(VertexBuffer::close);
            }
            lattice$observed = true;
        }
    }
}
