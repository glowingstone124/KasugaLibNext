package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * The result of a usable detached-view ray, including a miss. Positions are in world space. A miss
 * uses the ray endpoint as its location. Entity results refer to live client-side entities; this
 * object does not freeze their state.
 */
public final class GodViewPickResult {
    private final HitResult hit;
    private final BlockPos pos;
    private final Vec3 start, end, playerOffset;
    private final Holder<Block> block;
    private final Holder<Entity> entity;

    GodViewPickResult(HitResult hit, Vec3 start, Vec3 end, Vec3 playerCamera, BlockGetter world) {
        this.hit = hit;
        this.start = start;
        this.end = end;
        playerOffset = hit.getLocation().subtract(playerCamera);
        // A native clip can hand us the mutable DDA cursor. Snapshot the cell once for all listeners.
        pos = hit instanceof BlockHitResult b ? b.getBlockPos().immutable() : BlockPos.containing(hit.getLocation());
        block = hit.getType() == HitResult.Type.BLOCK
                ? world.getBlockState(pos).getBlockHolder() : null;
        entity = hit instanceof EntityHitResult e ? Holder.direct(e.getEntity()) : null;
    }

    /**
     * Tests whether the selected native result is a block or entity hit.
     *
     * @return true for a hit, false for a usable ray that missed
     */
    public boolean isHit() { return hit.getType() != HitResult.Type.MISS; }
    /**
     * Exposes the native result used to construct this observation.
     *
     * @return the original Minecraft hit result, including a possible {@code MISS}
     */
    public HitResult hitResult() { return hit; }
    /**
     * Returns the world-space intersection, or the ray endpoint for a native miss.
     *
     * @return position from the underlying hit result
     */
    public Vec3 location() { return hit.getLocation(); }
    /**
     * Returns an immutable copy of the selected voxel for native block results. This is
     * the selected cell itself, not its neighbor across the hit face. For an entity, the
     * cell is computed from its intersection position.
     *
     * @return voxel of the block hit, entity intersection or native miss
     */
    public BlockPos blockPos() { return pos; }
    /**
     * Returns the near-plane endpoint of the unprojected picking segment.
     *
     * @return world-space ray start, which can differ from the detached camera's eye
     */
    public Vec3 rayStart() { return start; }
    /**
     * Returns the far endpoint of the original segment, even when an earlier target was hit.
     *
     * @return world-space ray end
     */
    public Vec3 rayEnd() { return end; }
    /**
     * Returns the displacement from the player's camera at query time to the reported
     * location. This uses neither the detached camera as its origin nor the player's feet.
     *
     * @return hit or miss position minus the player-camera position, in world-space blocks
     */
    public Vec3 playerCameraOffset() { return playerOffset; }
    /**
     * Returns the holder matching the native result kind.
     *
     * @return block registry holder, direct holder of a live entity, or empty for a miss
     */
    public Optional<Holder<?>> holder() { return Optional.ofNullable(block != null ? block : entity); }
    /**
     * Identifies the selected block's type at query time.
     *
     * @return registry holder of the block type for a block hit; empty for entities and misses
     */
    public Optional<Holder<Block>> blockHolder() { return Optional.ofNullable(block); }
    /**
     * Exposes the exact live entity instance. For its registry type, use {@link #entityTypeHolder()}.
     *
     * @return a direct entity holder for an entity hit, otherwise empty
     */
    public Optional<Holder<Entity>> entityHolder() { return Optional.ofNullable(entity); }
    /**
     * Looks up the entity-type registry entry for the selected entity.
     *
     * @return the entity type's registry holder for an entity hit, otherwise empty
     */
    public Optional<Holder<EntityType<?>>> entityTypeHolder() {
        return entityHolder().map(h -> BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(h.value().getType()));
    }
}
