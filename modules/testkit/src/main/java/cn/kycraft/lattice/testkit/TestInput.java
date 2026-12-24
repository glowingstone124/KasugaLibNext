package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import java.util.Objects;

/**
 * Drives game input in an open single-client test step. These actions go to the game's
 * logical binding table or mouse handler, not the operating system. The step budget is
 * passed to the backend separately from the duration of a hold. Built-in and dynamic
 * bindings use options key names, so they follow the client's current mapping.
 *
 * <p>The integrated backend attempts release in a finally block after taps, clicks and
 * holds. If that cleanup cannot run immediately, it requests a managed release rather
 * than promising that a key or button was already cleared.</p>
 */
public final class TestInput {
    private final TestContext context;
    private final GameOperations operations;
    TestInput(TestContext context, GameOperations operations) { this.context = Objects.requireNonNull(context); this.operations = Objects.requireNonNull(operations); }
    private int budget(TestCapability... capabilities) { context.capabilityGuard().require(capabilities); context.ensureOpen();
        if (context.currentStepId() == null) throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        return context.currentStepTimeoutTicks(); }
    private static void requireTicks(int ticks) { if (ticks <= 0) throw new IllegalArgumentException("ticks must be positive"); }
    /**
     * Presses the built-in mapping once, queues one game click and releases the key on a
     * client tick.
     *
     * @param key logical gameplay key, independent of its assigned physical key
     */
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void tap(LogicalKey key) { operations.tap(Objects.requireNonNull(key), budget(TestCapability.CLIENT_INPUT)); }
    /**
     * Keeps the built-in mapping down for the requested client ticks, queues a click only on
     * the first tick, then attempts release.
     *
     * @param key logical gameplay key
     * @param ticks strictly positive number of client ticks
     * @throws IllegalArgumentException if ticks is not positive
     */
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK}) public void hold(LogicalKey key, int ticks) { requireTicks(ticks); operations.hold(Objects.requireNonNull(key), ticks, budget(TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK)); }
    /**
     * Explicitly sets the current mapping for a built-in key to up. Unlike end-of-hold
     * cleanup, failure to release this way is reported to the caller.
     *
     * @param key logical gameplay key
     */
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void release(LogicalKey key) { operations.release(Objects.requireNonNull(key), budget(TestCapability.CLIENT_INPUT)); }
    /**
     * Sends a button press to the game's mouse handler, waits one client tick, then
     * attempts release.
     *
     * @param button logical game mouse button
     */
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void click(MouseButton button) { operations.click(Objects.requireNonNull(button), budget(TestCapability.CLIENT_INPUT)); }
    /**
     * Sends one mouse-button press, waits the requested client ticks, then attempts release.
     *
     * @param button logical game mouse button
     * @param ticks strictly positive number of client ticks
     * @throws IllegalArgumentException if ticks is not positive
     */
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK}) public void hold(MouseButton button, int ticks) { requireTicks(ticks); operations.hold(Objects.requireNonNull(button), ticks, budget(TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK)); }
    /**
     * Sends a release for this button to the game's mouse handler.
     *
     * @param button logical game mouse button
     */
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void release(MouseButton button) { operations.release(Objects.requireNonNull(button), budget(TestCapability.CLIENT_INPUT)); }
    /**
     * Adds relative deltas to the game's accumulated mouse movement and asks its handler to
     * process them. These are not absolute cursor coordinates or rotation angles.
     *
     * @param dxPixels horizontal delta in pixels
     * @param dyPixels vertical delta in pixels
     */
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void moveMouse(int dxPixels, int dyPixels) { operations.moveMouse(dxPixels, dyPixels, budget(TestCapability.CLIENT_INPUT)); }
    /**
     * Resolves the options key name, presses the current mapping once, queues one game click
     * and releases it on a client tick.
     *
     * @param binding dynamic options key name to resolve against the current key mappings
     */
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void tap(LogicalBinding binding) { operations.tap(Objects.requireNonNull(binding), budget(TestCapability.CLIENT_INPUT)); }
    /**
     * Resolves the options key name during each hold tick, queues one click on the first
     * tick, and attempts release on completion.
     *
     * @param binding dynamic options key name
     * @param ticks strictly positive number of client ticks
     * @throws IllegalArgumentException if ticks is not positive
     */
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK}) public void hold(LogicalBinding binding, int ticks) { requireTicks(ticks); operations.hold(Objects.requireNonNull(binding), ticks, budget(TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK)); }
    /**
     * Explicitly releases the current mapping for the options key name. A missing mapping is
     * reported rather than silently substituting a physical key.
     *
     * @param binding dynamic options key name to look up
     */
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void release(LogicalBinding binding) { operations.release(Objects.requireNonNull(binding), budget(TestCapability.CLIENT_INPUT)); }
}
