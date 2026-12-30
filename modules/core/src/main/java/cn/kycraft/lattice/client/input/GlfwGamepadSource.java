package cn.kycraft.lattice.client.input;

import org.lwjgl.glfw.GLFWGamepadState;

import static org.lwjgl.glfw.GLFW.*;

final class GlfwGamepadSource implements Gamepads.Source {
    private final GLFWGamepadState state = GLFWGamepadState.create();

    @Override
    public String read(int slot, Gamepads.Sample target) {
        // One state query also checks presence and availability of a mapping.
        if (!glfwGetGamepadState(slot, state)) return null;
        unpack(state, target);
        return glfwGetJoystickGUID(slot);
    }

    @Override
    public String name(int slot) {
        String name = glfwGetGamepadName(slot);
        return name == null ? "Gamepad " + (slot + 1) : name;
    }

    static void unpack(GLFWGamepadState source, Gamepads.Sample target) {
        target.leftX = source.axes(GLFW_GAMEPAD_AXIS_LEFT_X);
        target.leftY = source.axes(GLFW_GAMEPAD_AXIS_LEFT_Y);
        target.rightX = source.axes(GLFW_GAMEPAD_AXIS_RIGHT_X);
        target.rightY = source.axes(GLFW_GAMEPAD_AXIS_RIGHT_Y);
        target.leftTrigger = source.axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER);
        target.rightTrigger = source.axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER);
        int buttons = 0;
        for (int i = 0; i <= GLFW_GAMEPAD_BUTTON_LAST; i++) {
            if (source.buttons(i) == GLFW_PRESS) buttons |= 1 << i;
        }
        target.buttons = buttons;
    }
}
