package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import java.util.Objects;

/**
 * Issues managed actions and reads snapshots for the player selected by the test. In a
 * single-client test each operation, including a read, requires its declared capabilities
 * and an active step; the backend receives that step's tick budget. A multiplayer
 * participant view instead checks the calling role's capabilities and sends a request with
 * an 80-tick budget. The available operations and observation side then depend on the role:
 * the client observes its own player; the dedicated server operates on the selected client's
 * server-side player.
 */
public final class TestPlayer {
    private final TestContext context;
    private final ParticipantContext participantContext;
    private final GameOperations operations;
    TestPlayer(TestContext context, GameOperations operations) { this.context = Objects.requireNonNull(context);this.participantContext=null; this.operations = Objects.requireNonNull(operations); }
    TestPlayer(ParticipantContext context,GameOperations operations){this.context=null;this.participantContext=Objects.requireNonNull(context);this.operations=Objects.requireNonNull(operations);}
    private int budget(TestCapability... capabilities) {
        if(participantContext!=null){
            if(participantContext.participant().role()==ParticipantRole.SERVER)participantContext.require(ParticipantCapability.SERVER_FIXTURE_CONTROL,ParticipantCapability.WORLD_TICK);
            else participantContext.require(ParticipantCapability.PLAYER_STATE,ParticipantCapability.CLIENT_INPUT,ParticipantCapability.WORLD_TICK);
            return 80;
        }
        context.capabilityGuard().require(capabilities); context.ensureOpen();
        if (context.currentStepId() == null) throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        return context.currentStepTimeoutTicks(); }
    /**
     * Requests an absolute teleport. The integrated backend checks the server position after
     * the matching client acknowledgement; a multiplayer client participant cannot issue this
     * server-fixture operation on itself.
     *
     * @param pos requested world position, not a relative offset
     */
    @RequiresCapability({TestCapability.PLAYER_MOVEMENT, TestCapability.WORLD_TICK}) public void teleportTo(Vec3 pos) { operations.teleport(Objects.requireNonNull(pos), budget(TestCapability.PLAYER_MOVEMENT, TestCapability.WORLD_TICK)); }
    /**
     * Sets a persistent movement direction, not a destination. The client maps the horizontal
     * components against its yaw to choose movement keys on each tick. Use {@link #stopMoving()}
     * to clear the request; a dedicated server participant does not drive directional client input.
     *
     * @param direction nonzero world-space direction
     */
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void moveToward(Vec3 direction) { operations.moveToward(Objects.requireNonNull(direction), budget(TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    /**
     * Clears the directional movement request. On the client this releases forward, back,
     * left and right; sneak, sprint and repeated jump have their own controls.
     */
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void stopMoving() { operations.stopMoving(budget(TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    /**
     * Turns the player to look from its eye position toward the center of a block.
     *
     * @param pos block whose center is the aim point
     */
    @RequiresCapability(TestCapability.PLAYER_STATE) public void lookAt(BlockPos pos) { operations.lookAt(Objects.requireNonNull(pos), budget(TestCapability.PLAYER_STATE)); }
    /**
     * Requests a main-hand interaction with a block. The integrated backend uses a top-face
     * hit and the server game mode, not a desktop click.
     *
     * @param pos target block position
     */
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void useItemOn(BlockPos pos) { operations.useItemOn(Objects.requireNonNull(pos), budget(TestCapability.SERVER_INTERACTION)); }
    /**
     * Requests use of the current main-hand item without specifying a hit block or entity.
     */
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void useItem() { operations.useItem(budget(TestCapability.SERVER_INTERACTION)); }
    /**
     * Requests a gameplay attack on the entity identified by the reference. Resolution and
     * interaction checks run on the backend handling this player.
     *
     * @param entity reference to the target in-game entity
     */
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void attack(EntityRef entity) { operations.attack(Objects.requireNonNull(entity), budget(TestCapability.SERVER_INTERACTION)); }
    /**
     * Requests that the backend break the target block using its player game mode. The
     * integrated backend checks reach and permission before dispatching the request.
     *
     * @param pos target block position
     */
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void breakBlock(BlockPos pos) { operations.breakBlock(Objects.requireNonNull(pos), budget(TestCapability.SERVER_INTERACTION)); }
    /**
     * Requests a main-hand interaction with the referenced entity rather than an attack.
     *
     * @param entity reference to the target in-game entity
     */
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void interactEntity(EntityRef entity) { operations.interactEntity(Objects.requireNonNull(entity), budget(TestCapability.SERVER_INTERACTION)); }
    /**
     * Requests one jump. It does not enable repeated jumping or wait for the player to land.
     */
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void jump() { operations.jump(budget(TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    /**
     * Sets the managed sneak state without changing the requested movement direction.
     *
     * @param enabled whether sneak should remain active
     */
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void sneak(boolean enabled) { operations.sneak(enabled, budget(TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    /**
     * Sets the managed sprint state; this requests sprinting rather than verifying player speed.
     *
     * @param enabled whether sprint should remain active
     */
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void sprint(boolean enabled) { operations.sprint(enabled, budget(TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    /**
     * Enables or disables sustained jumping independently of a single {@link #jump()} call.
     *
     * @param enabled whether the backend should continue requesting jumps
     */
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void jumpRepeatedly(boolean enabled) { operations.jumpRepeatedly(enabled, budget(TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    /**
     * Places one stack of a registered item in the first empty hotbar slot. The integrated
     * and dedicated-server implementations do not merge with an existing stack. A multiplayer
     * client participant cannot issue this inventory-fixture operation.
     *
     * @param item registered item identifier
     * @param count positive item count, no greater than the item's default maximum stack size
     * @return zero-based hotbar slot that received the stack
     */
    @RequiresCapability(TestCapability.PLAYER_STATE) public int getItem(ItemId item, int count) { return operations.getItem(Objects.requireNonNull(item), count, budget(TestCapability.PLAYER_STATE)); }
    /**
     * Selects an existing hotbar slot without modifying its contents.
     *
     * @param index zero-based slot from 0 through 8
     */
    @RequiresCapability(TestCapability.PLAYER_STATE) public void selectSlot(int index) { operations.selectSlot(index, budget(TestCapability.PLAYER_STATE)); }
    /**
     * Requests a drop from the selected hotbar stack.
     *
     * @param wholeStack true to drop the entire stack, false to drop a single item
     */
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void drop(boolean wholeStack) { operations.drop(wholeStack, budget(TestCapability.SERVER_INTERACTION)); }
    /**
     * Reads the player's current base position on the observing backend.
     *
     * @return an immutable world-space position in blocks
     */
    @RequiresCapability(TestCapability.PLAYER_STATE) public Vec3 selfPos() { return operations.selfPos(budget(TestCapability.PLAYER_STATE)); }
    /**
     * Reads the player's eye position, which can differ from its base position as pose changes.
     *
     * @return an immutable world-space eye position in blocks
     */
    @RequiresCapability(TestCapability.PLAYER_STATE) public Vec3 selfEyePos() { return operations.selfEyePos(budget(TestCapability.PLAYER_STATE)); }
    /**
     * Reads the player's current orientation on the observing backend.
     *
     * @return immutable yaw and pitch in degrees
     */
    @RequiresCapability(TestCapability.PLAYER_STATE) public PlayerRotation selfRotation() { return operations.selfRotation(budget(TestCapability.PLAYER_STATE)); }
    /**
     * Reads base position, eye position, yaw and pitch together in a single backend operation.
     *
     * @return immutable values from that observation, not a live player reference
     */
    @RequiresCapability(TestCapability.PLAYER_STATE) public PlayerSnapshot selfSnapshot() { return operations.selfSnapshot(budget(TestCapability.PLAYER_STATE)); }
}
