package cn.kycraft.lattice.client.input;

import cn.kycraft.lattice.client.input.GamepadState.Button;
import cn.kycraft.lattice.client.input.GamepadState.Status;
import cn.kycraft.lattice.client.input.GamepadState.Stick;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFWGamepadState;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

class GamepadsTest {
    private static final float EPSILON = 1e-6f;
    private final FakeSource source = new FakeSource();
    private final Gamepads pads = new Gamepads(source, .2f, .1f);

    @Test
    void emptyAndUnmappedDevicesStayInvisible() {
        List<GamepadState> none = pads.poll(true);
        assertTrue(none.isEmpty());
        assertSame(none, pads.poll(false));
        assertEquals(0, source.names);
        assertEquals(2 * (GLFW_JOYSTICK_LAST + 1), source.reads);
    }

    @Test
    void independentConnectionsCanShareGuidAndSnapshotsOutliveLaterPolls() {
        GLFWGamepadState high = source.connect(GLFW_JOYSTICK_LAST, "twins");
        GLFWGamepadState low = source.connect(GLFW_JOYSTICK_1, "twins");
        List<GamepadState> connected = pads.poll(true);
        assertEquals(2, connected.size());
        assertThrows(UnsupportedOperationException.class, connected::clear);
        GamepadState first = connected.getFirst();
        assertEquals(GLFW_JOYSTICK_1, first.device().slot());
        assertEquals(GLFW_JOYSTICK_LAST, connected.getLast().device().slot());
        assertNotEquals(first.device().connection(), connected.getLast().device().connection());
        assertEquals("Pad 0", first.device().name());
        assertEquals(Status.CONNECTED, first.status());
        high.buttons(GLFW_GAMEPAD_BUTTON_B, (byte) GLFW_PRESS);
        low.buttons(GLFW_GAMEPAD_BUTTON_A, (byte) GLFW_PRESS);
        List<GamepadState> down = pads.poll(true);
        assertTrue(down.getFirst().pressed(Button.A));
        assertFalse(down.getFirst().down(Button.B));
        assertTrue(down.getLast().pressed(Button.B));
        assertFalse(first.down(Button.A));
        List<GamepadState> held = pads.poll(true);
        assertEquals(Status.PRESENT, held.getFirst().status());
        assertSame(first.device(), held.getFirst().device());
        assertTrue(held.getFirst().down(Button.A));
        assertFalse(held.getFirst().pressed(Button.A));
        assertSame(held, pads.poll(true));
        low.buttons(GLFW_GAMEPAD_BUTTON_A, (byte) GLFW_RELEASE);
        assertTrue(pads.poll(true).getFirst().released(Button.A));
        assertFalse(pads.poll(true).getFirst().released(Button.A));
        assertTrue(down.getFirst().pressed(Button.A));
        assertEquals(2, source.names);
    }

    @Test
    void glfwMappingIncludesEveryStandardButtonOnce() {
        GLFWGamepadState raw = source.connect(3, "mapped");
        pads.poll(true);
        Button[] mapping = { Button.A, Button.B, Button.X, Button.Y, Button.LEFT_BUMPER, Button.RIGHT_BUMPER,
                Button.BACK, Button.START, Button.GUIDE, Button.LEFT_THUMB, Button.RIGHT_THUMB,
                Button.DPAD_UP, Button.DPAD_RIGHT, Button.DPAD_DOWN, Button.DPAD_LEFT };
        assertEquals(GLFW_GAMEPAD_BUTTON_LAST + 1, mapping.length);
        for (int i = 0; i < mapping.length; i++) {
            raw.buttons(i, (byte) GLFW_PRESS);
            GamepadState state = pads.poll(true).getFirst();
            for (Button b : Button.values()) assertEquals(b == mapping[i], state.pressed(b));
            if (i > 0) assertTrue(state.released(mapping[i - 1]));
            raw.buttons(i, (byte) GLFW_RELEASE);
        }
    }

    @Test
    void sticksRescaleRadiusWithoutSquaringDiagonalsOrSwappingAxes() {
        GLFWGamepadState raw = source.connect(1, "analog");
        pads.poll(true);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, .15f).axes(GLFW_GAMEPAD_AXIS_LEFT_Y, -.10f);
        raw.axes(GLFW_GAMEPAD_AXIS_RIGHT_X, .36f).axes(GLFW_GAMEPAD_AXIS_RIGHT_Y, -.48f);
        GamepadState first = pads.poll(true).getFirst();
        assertEquals(Stick.CENTER, first.leftStick());
        assertEquals(.30f, first.rightStick().x(), EPSILON);
        assertEquals(-.40f, first.rightStick().y(), EPSILON);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, -1).axes(GLFW_GAMEPAD_AXIS_LEFT_Y, 1);
        Stick diagonal = pads.poll(true).getFirst().leftStick();
        assertEquals(-Math.sqrt(.5), diagonal.x(), EPSILON);
        assertEquals(Math.sqrt(.5), diagonal.y(), EPSILON);
        assertSame(diagonal, pads.poll(true).getFirst().leftStick());
        raw.axes(GLFW_GAMEPAD_AXIS_RIGHT_X, .16f).axes(GLFW_GAMEPAD_AXIS_RIGHT_Y, .16f);
        assertTrue(pads.poll(true).getFirst().rightStick().x() > 0);
    }

    @Test
    void triggersNormalizeIndependentlyFromReleasedToFullyDepressed() {
        GLFWGamepadState raw = source.connect(2, "analog");
        pads.poll(true);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER, -.85f).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, .1f);
        GamepadState state = pads.poll(true).getFirst();
        assertEquals(0, state.leftTrigger());
        assertEquals(.5f, state.rightTrigger(), EPSILON);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER, 1).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, -1);
        state = pads.poll(true).getFirst();
        assertEquals(1, state.leftTrigger());
        assertEquals(0, state.rightTrigger());
    }

    @Test
    void malformedAxesAreNeutralOrClamped() {
        GLFWGamepadState raw = source.connect(1, "analog");
        pads.poll(true);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, Float.NaN).axes(GLFW_GAMEPAD_AXIS_LEFT_Y, .8f);
        raw.axes(GLFW_GAMEPAD_AXIS_RIGHT_X, 2);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER, Float.POSITIVE_INFINITY).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, 12);
        GamepadState state = pads.poll(true).getFirst();
        assertEquals(Stick.CENTER, state.leftStick());
        assertEquals(1, state.rightStick().x());
        assertEquals(0, state.leftTrigger());
        assertEquals(1, state.rightTrigger());
    }

    @Test
    void focusLossReleasesOnceAndEachControlRearmsSeparately() {
        GLFWGamepadState raw = source.connect(4, "focus");
        pads.poll(true);
        raw.buttons(GLFW_GAMEPAD_BUTTON_A, (byte) GLFW_PRESS).axes(GLFW_GAMEPAD_AXIS_RIGHT_Y, 1)
                .axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER, .9f);
        assertTrue(pads.poll(true).getFirst().pressed(Button.A));
        GamepadState inactive = pads.poll(false).getFirst();
        assertTrue(inactive.released(Button.A));
        assertEquals(Stick.CENTER, inactive.rightStick());
        assertEquals(0f, inactive.leftTrigger());
        assertFalse(pads.poll(false).getFirst().released(Button.A));
        GamepadState resumed = pads.poll(true).getFirst();
        assertFalse(resumed.down(Button.A));
        assertEquals(0f, resumed.leftTrigger());
        assertEquals(Stick.CENTER, resumed.rightStick());
        raw.buttons(GLFW_GAMEPAD_BUTTON_Y, (byte) GLFW_PRESS).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, 1);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, -1);
        GamepadState live = pads.poll(true).getFirst();
        assertTrue(live.pressed(Button.Y));
        assertEquals(-1, live.leftStick().x());
        assertEquals(1, live.rightTrigger());
        assertFalse(live.down(Button.A));
        raw.buttons(GLFW_GAMEPAD_BUTTON_A, (byte) GLFW_RELEASE).axes(GLFW_GAMEPAD_AXIS_RIGHT_Y, .1f)
                .axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER, -1);
        assertFalse(pads.poll(true).getFirst().released(Button.A));
        raw.buttons(GLFW_GAMEPAD_BUTTON_A, (byte) GLFW_PRESS).axes(GLFW_GAMEPAD_AXIS_RIGHT_Y, -1)
                .axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER, 1);
        GamepadState armed = pads.poll(true).getFirst();
        assertTrue(armed.pressed(Button.A));
        assertEquals(-1, armed.rightStick().y());
        assertEquals(1, armed.leftTrigger());
    }

    @Test
    void invalidReadingCannotArmHeldControlsOnFirstConnection() {
        GLFWGamepadState raw = source.connect(5, "invalid");
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, Float.NaN).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, Float.NaN);
        pads.poll(true);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, .9f).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, 1);
        GamepadState guarded = pads.poll(true).getFirst();
        assertEquals(Stick.CENTER, guarded.leftStick());
        assertEquals(0, guarded.rightTrigger());
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, 0).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, -1);
        pads.poll(true);
        raw.axes(GLFW_GAMEPAD_AXIS_LEFT_X, .9f).axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, 1);
        GamepadState active = pads.poll(true).getFirst();
        assertTrue(active.leftStick().x() > 0);
        assertEquals(1, active.rightTrigger());
    }

    @Test
    void disconnectedDeviceReleasesOnceThenReconnectStartsNeutral() {
        GLFWGamepadState raw = source.connect(8, "same-pad");
        GamepadState initial = pads.poll(true).getFirst();
        raw.buttons(GLFW_GAMEPAD_BUTTON_X, (byte) GLFW_PRESS).axes(GLFW_GAMEPAD_AXIS_LEFT_X, 1);
        assertTrue(pads.poll(true).getFirst().down(Button.X));
        source.guids[8] = null;
        GamepadState removed = pads.poll(true).getFirst();
        assertEquals(Status.DISCONNECTED, removed.status());
        assertEquals(Stick.CENTER, removed.leftStick());
        assertTrue(removed.released(Button.X));
        assertFalse(removed.down(Button.X));
        assertTrue(pads.poll(true).isEmpty());
        source.guids[8] = "same-pad";
        GamepadState back = pads.poll(true).getFirst();
        assertEquals(Status.CONNECTED, back.status());
        assertNotEquals(initial.device().connection(), back.device().connection());
        assertFalse(back.down(Button.X));
        assertEquals(Stick.CENTER, back.leftStick());
    }

    @Test
    void replacedGuidInOccupiedSlotDisconnectsBeforeReconnecting() {
        GLFWGamepadState raw = source.connect(0, "old");
        pads.poll(true);
        raw.buttons(GLFW_GAMEPAD_BUTTON_START, (byte) GLFW_PRESS);
        pads.poll(true);
        source.guids[0] = "new";
        List<GamepadState> swap = pads.poll(true);
        assertEquals(2, swap.size());
        assertEquals(Status.DISCONNECTED, swap.getFirst().status());
        assertTrue(swap.getFirst().released(Button.START));
        assertEquals("old", swap.getFirst().device().guid());
        assertEquals("new", swap.getLast().device().guid());
        assertFalse(swap.getLast().pressed(Button.START));
        assertEquals(Status.CONNECTED, swap.getLast().status());
        assertEquals(1, pads.poll(true).size());
    }

    @Test
    void refusesInvalidCalibrationAndCrossThreadPolling() {
        for (float value : new float[] {-.01f, 1, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new Gamepads(source, value, 0));
            assertThrows(IllegalArgumentException.class, () -> new Gamepads(source, 0, value));
        }
        FutureTask<List<GamepadState>> task = new FutureTask<>(() -> pads.poll(true));
        new Thread(task).start();
        ExecutionException error = assertThrows(ExecutionException.class, task::get);
        assertTrue(error.getCause() instanceof IllegalStateException);
        assertEquals(0, source.reads);
    }

    // Exercise the actual LWJGL layout and production decoder without initializing
    // GLFW, owning a window, or requiring devices on the test machine.
    private static final class FakeSource implements Gamepads.Source {
        private final String[] guids = new String[GLFW_JOYSTICK_LAST + 1];
        private final GLFWGamepadState[] states = new GLFWGamepadState[guids.length];
        private int names;
        private int reads;

        GLFWGamepadState connect(int slot, String guid) {
            guids[slot] = guid;
            states[slot] = GLFWGamepadState.create().axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER, -1)
                    .axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER, -1);
            return states[slot];
        }

        @Override
        public String read(int slot, Gamepads.Sample target) {
            reads++;
            if (guids[slot] == null) return null;
            GlfwGamepadSource.unpack(states[slot], target);
            return guids[slot];
        }

        @Override
        public String name(int slot) {
            names++;
            return "Pad " + slot;
        }
    }
}
