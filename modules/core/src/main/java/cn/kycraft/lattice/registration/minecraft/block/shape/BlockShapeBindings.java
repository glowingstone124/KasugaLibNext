package cn.kycraft.lattice.registration.minecraft.block.shape;

import cn.kycraft.lattice.geometry.Shape;
import cn.kycraft.lattice.mixins.BlockPropertiesAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Resolves block-state query slots from a compiled per-block table. Installation converts authoring geometry once; lookup uses the captured state identity and the requested slot.
 */
public final class BlockShapeBindings {
    private static final Map<Block, InstalledBlockShapes> INSTALLED = new ConcurrentHashMap<>();

    private BlockShapeBindings() {
    }

    /**
     * Installs a nonempty plan with ordinary collision bounds. Register it after construction of the block and before initialization of the state shape caches. An empty plan leaves existing bindings as they are.
     *
     * @param block registry object owning the state table
     * @param plan per-state input selections
     * @throws NullPointerException if either input is null
     * @throws IllegalArgumentException if a state key, slot alias cycle or geometry is invalid
     * @throws IllegalStateException if installing a nonempty plan would replace an existing table
     */
    public static void install(Block block, BlockShapePlan plan) {
        install(block, plan, state -> false);
    }

    /**
     * Compiles each specified state and publishes the table for this block. The predicate can clip bound collision geometry to the unit anchor cell; {@link #resolveFull} retains the full collision geometry for companion cells. Missing support and occlusion may derive from collision and outline respectively. Explicit native selections preserve delegation.
     *
     * @param block registry object owning the state table
     * @param plan per-state input selections
     * @param clipCollisionToAnchor predicate evaluated for each state named in the plan
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if a state key, slot alias cycle or geometry is invalid
     * @throws IllegalStateException if installing a nonempty plan would replace an existing table
     */
    public static void install(
            Block block,
            BlockShapePlan plan,
            Predicate<BlockState> clipCollisionToAnchor
    ) {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(clipCollisionToAnchor, "clipCollisionToAnchor");
        if (plan.isEmpty()) return;
        if (INSTALLED.containsKey(block)) {
            throw new IllegalStateException("Shape bindings are already installed for " + block);
        }

        InstalledBlockShapes compiled = compile(block, plan, clipCollisionToAnchor);
        if (INSTALLED.putIfAbsent(block, compiled) != null) {
            throw new IllegalStateException("Shape bindings are already installed for " + block);
        }
    }

    /**
     * Tests whether the block currently owns a compiled, nonempty state table.
     *
     * @param block block to inspect
     * @return true if a table is installed
     * @throws NullPointerException if the block is null
     */
    public static boolean isInstalled(Block block) {
        return INSTALLED.containsKey(block);
    }

    /**
     * Removes the table for subsequent lookups. Tests and controlled lifecycle code can use this to release a registration; an absent table is already clear.
     *
     * @param block block whose table to remove
     * @throws NullPointerException if the block is null
     */
    public static void uninstall(Block block) {
        INSTALLED.remove(Objects.requireNonNull(block, "block"));
    }

    /**
     * Looks up ordinary query geometry, including any selected anchor-cell collision clipping. Delegated or unbound queries evaluate the supplied native operation; an explicitly empty binding returns its empty voxel shape.
     *
     * @param state exact current Minecraft block state
     * @param slot shape query to resolve
     * @param nativeQuery original host operation for this query
     * @return cached bound shape or the result of the fallback
     * @throws NullPointerException if a required argument is null
     */
    public static VoxelShape resolve(
            BlockState state,
            ShapeSlot slot,
            Supplier<VoxelShape> nativeQuery
    ) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(nativeQuery, "nativeQuery");
        InstalledBlockShapes installed = INSTALLED.get(state.getBlock());
        if (installed == null) return nativeQuery.get();
        ResolvedState statePlan = installed.states().get(state);
        if (statePlan == null) return nativeQuery.get();
        VoxelShape shape = statePlan.shapes()[slot.ordinal()];
        return shape == null ? nativeQuery.get() : shape;
    }

    /**
     * Looks up geometry before the optional anchor-cell collision intersection. It shares the ordinary fallback for native and unbound queries. Block collision and state occlusion policy are already applied before this snapshot.
     *
     * @param state exact current Minecraft block state
     * @param slot shape query to resolve
     * @param nativeQuery original host operation for this query
     * @return full cached bound shape or the result of the fallback
     * @throws NullPointerException if a required argument is null
     */
    public static VoxelShape resolveFull(
            BlockState state,
            ShapeSlot slot,
            Supplier<VoxelShape> nativeQuery
    ) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(nativeQuery, "nativeQuery");
        InstalledBlockShapes installed = INSTALLED.get(state.getBlock());
        if (installed == null) return nativeQuery.get();
        ResolvedState statePlan = installed.states().get(state);
        if (statePlan == null) return nativeQuery.get();
        VoxelShape shape = statePlan.fullShapes()[slot.ordinal()];
        return shape == null ? nativeQuery.get() : shape;
    }

    /**
     * Returns the explicit occlusion binding before vanilla face occlusion policy is applied.
     * Renderers can use this geometry independently of {@link BlockState#canOcclude()}.
     *
     * @param state exact registered state to query
     * @return cached block-local shape in block units (including an explicit empty shape),
     *         or {@code null} for an unbound, native or implicitly derived slot
     * @throws NullPointerException if the state is null
     */
    @Nullable
    public static VoxelShape authoredOcclusion(BlockState state) {
        InstalledBlockShapes installed = INSTALLED.get(state.getBlock());
        if (installed == null) return null;
        ResolvedState resolved = installed.states().get(state);
        return resolved == null ? null : resolved.authoredOcclusion();
    }

    private static InstalledBlockShapes compile(
            Block block,
            BlockShapePlan plan,
            Predicate<BlockState> clipCollisionToAnchor
    ) {
        IdentityHashMap<BlockState, ResolvedState> byState = new IdentityHashMap<>();
        Map<BlockStateKey, BlockState> declaredStates = new HashMap<>();
        Map<Shape, VoxelShape> converted = new HashMap<>();
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            declaredStates.put(BlockStateKey.of(state), state);
        }

        for (Map.Entry<BlockStateKey, BlockStateShapeBinding> entry : plan.states().entrySet()) {
            BlockState state = declaredStates.get(entry.getKey());
            if (state == null) {
                throw new IllegalArgumentException(
                        "Shape plan contains state " + entry.getKey().values()
                                + " that is not declared by " + block);
            }
            byState.put(
                    state,
                    resolveState(
                            block,
                            state,
                            entry.getValue(),
                            converted,
                            clipCollisionToAnchor.test(state)
                    )
            );
        }
        return new InstalledBlockShapes(byState);
    }

    private static ResolvedState resolveState(
            Block block,
            BlockState state,
            BlockStateShapeBinding binding,
            Map<Shape, VoxelShape> converted,
            boolean clipCollisionToAnchor
    ) {
        EnumMap<ShapeSlot, VoxelShape> shapes = new EnumMap<>(ShapeSlot.class);
        Map<ShapeSlot, ShapeSelection> selections = binding.selections();
        VoxelShape authoredOcclusion = null;

        for (ShapeSlot slot : ShapeSlot.values()) {
            ShapeSelection selection = selections.getOrDefault(slot, ShapeSelection.MISSING);
            Shape resolved = resolveGeometry(selections, slot, new EnumMap<>(ShapeSlot.class));
            if (selection instanceof ShapeSelection.Missing) {
                if (slot == ShapeSlot.SUPPORT) {
                    resolved = resolveGeometry(
                            selections,
                            ShapeSlot.COLLISION,
                            new EnumMap<>(ShapeSlot.class)
                    );
                } else if (slot == ShapeSlot.OCCLUSION) {
                    resolved = resolveGeometry(
                            selections,
                            ShapeSlot.SHAPE,
                            new EnumMap<>(ShapeSlot.class)
                    );
                }
            }
            if (resolved == null) continue;

            VoxelShape voxel = converted.computeIfAbsent(resolved, MinecraftShapeAdapter::toVoxelShape);
            if (slot == ShapeSlot.COLLISION && !hasCollision(block)) {
                voxel = Shapes.empty();
            } else if (slot == ShapeSlot.OCCLUSION) {
                if (!(selection instanceof ShapeSelection.Missing)) authoredOcclusion = voxel;
                if (!state.canOcclude()) voxel = Shapes.empty();
            }
            shapes.put(slot, voxel);
        }

        VoxelShape[] indexed = new VoxelShape[ShapeSlot.values().length];
        for (Map.Entry<ShapeSlot, VoxelShape> entry : shapes.entrySet()) {
            indexed[entry.getKey().ordinal()] = entry.getValue();
        }
        VoxelShape[] full = indexed.clone();
        if (clipCollisionToAnchor) {
            VoxelShape collision = indexed[ShapeSlot.COLLISION.ordinal()];
            if (collision != null) {
                indexed[ShapeSlot.COLLISION.ordinal()] = Shapes.join(
                        collision,
                        Shapes.block(),
                        BooleanOp.AND
                );
            }
        }
        return new ResolvedState(indexed, full, authoredOcclusion);
    }

    private static Shape resolveGeometry(
            Map<ShapeSlot, ShapeSelection> selections,
            ShapeSlot wanted,
            EnumMap<ShapeSlot, Boolean> visiting
    ) {
        if (visiting.put(wanted, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("Cyclic block shape-slot alias involving " + wanted);
        }
        try {
            ShapeSelection selection = selections.getOrDefault(wanted, ShapeSelection.MISSING);
            return switch (selection) {
                case ShapeSelection.Geometry geometry -> geometry.shape();
                case ShapeSelection.Empty ignored -> Shape.empty();
                case ShapeSelection.Alias alias ->
                        resolveGeometry(selections, alias.target(), visiting);
                case ShapeSelection.Missing ignored -> null;
                case ShapeSelection.Native ignored -> null;
            };
        } finally {
            visiting.remove(wanted);
        }
    }

    private static boolean hasCollision(Block block) {
        return !(block.properties() instanceof BlockPropertiesAccess access)
                || access.lattice$hasCollision();
    }

    private record InstalledBlockShapes(Map<BlockState, ResolvedState> states) {
        private InstalledBlockShapes(Map<BlockState, ResolvedState> states) {
            this.states = Collections.unmodifiableMap(new IdentityHashMap<>(states));
        }
    }

    private record ResolvedState(VoxelShape[] shapes, VoxelShape[] fullShapes, @Nullable VoxelShape authoredOcclusion) {
    }
}
