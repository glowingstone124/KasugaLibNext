package cn.kycraft.lattice.client.input;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Immutable reading of one mapped controller in a {@link Gamepads#poll(boolean)} result.
 * A reading can be retained or shared with other threads. Each edge belongs to this poll.
 */
public final class GamepadState {
    /**
     * Identity for one observed connection. Compare the connection numbers within one poller.
     * Several controllers of the same model can share the same mapping GUID.
     *
     * @param slot GLFW joystick slot, starting at zero and reusable after removal
     * @param connection monotonically increasing number assigned by this poller
     * @param name human-readable gamepad mapping name
     * @param guid GLFW joystick mapping GUID
     */
    public record Device(int slot, long connection, String name, String guid) {}

    /**
     * Radially calibrated stick, bounded to the unit circle.
     *
     * @param x left to right in [-1, 1]
     * @param y up to down in [-1, 1], following GLFW
     */
    public record Stick(float x, float y) {
        static final Stick CENTER = new Stick(0, 0);
    }

    /** Lifecycle of a connection during this poll. */
    public enum Status {
        /** First reading. Each control starts reporting after it has been at rest. */
        CONNECTED,
        /** Subsequent reading of the same controller. */
        PRESENT,
        /** Final neutral reading, including releases of previously held buttons. */
        DISCONNECTED
    }

    /** Standard GLFW layout. Face buttons use their physical positions in the Xbox layout. */
    public enum Button {
        /** South face button. */ A(GLFW_GAMEPAD_BUTTON_A),
        /** East face button. */ B(GLFW_GAMEPAD_BUTTON_B),
        /** West face button. */ X(GLFW_GAMEPAD_BUTTON_X),
        /** North face button. */ Y(GLFW_GAMEPAD_BUTTON_Y),
        /** Left shoulder. */ LEFT_BUMPER(GLFW_GAMEPAD_BUTTON_LEFT_BUMPER),
        /** Right shoulder. */ RIGHT_BUMPER(GLFW_GAMEPAD_BUTTON_RIGHT_BUMPER),
        /** Back or select. */ BACK(GLFW_GAMEPAD_BUTTON_BACK),
        /** Start or menu. */ START(GLFW_GAMEPAD_BUTTON_START),
        /** System or guide. */ GUIDE(GLFW_GAMEPAD_BUTTON_GUIDE),
        /** Left stick click. */ LEFT_THUMB(GLFW_GAMEPAD_BUTTON_LEFT_THUMB),
        /** Right stick click. */ RIGHT_THUMB(GLFW_GAMEPAD_BUTTON_RIGHT_THUMB),
        /** Direction pad up. */ DPAD_UP(GLFW_GAMEPAD_BUTTON_DPAD_UP),
        /** Direction pad right. */ DPAD_RIGHT(GLFW_GAMEPAD_BUTTON_DPAD_RIGHT),
        /** Direction pad down. */ DPAD_DOWN(GLFW_GAMEPAD_BUTTON_DPAD_DOWN),
        /** Direction pad left. */ DPAD_LEFT(GLFW_GAMEPAD_BUTTON_DPAD_LEFT);

        final int mask;

        Button(int index) {
            mask = 1 << index;
        }
    }

    private final Device device;
    private final Status status;
    private final Stick leftStick;
    private final Stick rightStick;
    private final float leftTrigger;
    private final float rightTrigger;
    private final int buttons;
    private final int changed;

    GamepadState(Device device, Status status, Stick leftStick, Stick rightStick,
                 float leftTrigger, float rightTrigger, int buttons, int changed) {
        this.device = device;
        this.status = status;
        this.leftStick = leftStick;
        this.rightStick = rightStick;
        this.leftTrigger = leftTrigger;
        this.rightTrigger = rightTrigger;
        this.buttons = buttons;
        this.changed = changed;
    }

    /** @return stable identity of this connection, including its final reading */
    public Device device() { return device; }

    /** @return lifecycle change observed in this poll */
    public Status status() { return status; }

    /** @return calibrated left stick, centered when inactive */
    public Stick leftStick() { return leftStick; }

    /** @return calibrated right stick, centered when inactive */
    public Stick rightStick() { return rightStick; }

    /** @return left trigger travel from released (0) to fully depressed (1) */
    public float leftTrigger() { return leftTrigger; }

    /** @return right trigger travel from released (0) to fully depressed (1) */
    public float rightTrigger() { return rightTrigger; }

    /**
     * @param button standard controller button
     * @return whether the button is currently held
     */
    public boolean down(Button button) {
        return (buttons & button.mask) != 0;
    }

    /**
     * @param button standard controller button
     * @return whether the button became held since the preceding poll
     */
    public boolean pressed(Button button) {
        return (buttons & changed & button.mask) != 0;
    }

    /**
     * @param button standard controller button
     * @return whether the button was released, including focus loss or disconnection
     */
    public boolean released(Button button) {
        return (~buttons & changed & button.mask) != 0;
    }

    int buttons() { return buttons; }
    boolean hasEdges() { return changed != 0; }
}
