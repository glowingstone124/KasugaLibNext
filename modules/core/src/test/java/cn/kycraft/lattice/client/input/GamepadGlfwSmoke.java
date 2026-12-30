package cn.kycraft.lattice.client.input;

import org.lwjgl.glfw.GLFWJoystickCallback;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/** Standalone main-thread smoke test, run in a private process with a desktop session. */
final class GamepadGlfwSmoke {
    public static void main(String[] args) {
        assertTrue(glfwInit(), "GLFW initialization");
        try (GLFWJoystickCallback host = GLFWJoystickCallback.create((slot, event) -> {})) {
            GLFWJoystickCallback saved = glfwSetJoystickCallback(host);
            try {
                Gamepads poller = Gamepads.glfw();
                glfwPollEvents();
                List<GamepadState> devices = poller.poll(true);
                for (GamepadState state : devices) {
                    assertEquals(GamepadState.Status.CONNECTED, state.status());
                    assertTrue(glfwJoystickIsGamepad(state.device().slot()));
                    assertEquals(glfwGetJoystickGUID(state.device().slot()), state.device().guid());
                }
                for (int i = 0; i < 120; i++) {
                    glfwPollEvents();
                    boolean active = i < 40 || i >= 80;
                    for (GamepadState state : poller.poll(active)) {
                        assertTrue(state.leftTrigger() >= 0 && state.leftTrigger() <= 1);
                        assertTrue(state.rightTrigger() >= 0 && state.rightTrigger() <= 1);
                        assertStick(state.leftStick());
                        assertStick(state.rightStick());
                        if (!active) {
                            for (GamepadState.Button button : GamepadState.Button.values()) assertFalse(state.down(button));
                            assertEquals(GamepadState.Stick.CENTER, state.leftStick());
                            assertEquals(GamepadState.Stick.CENTER, state.rightStick());
                            assertEquals(0, state.leftTrigger());
                            assertEquals(0, state.rightTrigger());
                        }
                    }
                }
                assertEquals(GLFW_NO_ERROR, glfwGetError(null));
                System.out.println("GLFW " + glfwGetVersionString() + " mapped=" + devices.size() + " polls=121");
            } finally {
                GLFWJoystickCallback current = glfwSetJoystickCallback(saved);
                assertNotNull(current);
                assertEquals(host.address(), current.address(), "Host callback must remain installed");
            }
        } finally {
            glfwTerminate();
        }
    }

    private static void assertStick(GamepadState.Stick stick) {
        assertTrue(Math.hypot(stick.x(), stick.y()) <= 1.000001);
    }
}
