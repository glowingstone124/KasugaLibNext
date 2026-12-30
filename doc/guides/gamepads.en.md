# Gamepad input

Create one `Gamepads` on the client main thread after GLFW initialization. Call `poll(active)` once per frame or client tick after the host processes platform events. Share the immutable snapshots among consumers that need the same button edges. The application chooses action bindings.

```java
import cn.kycraft.lattice.client.input.Gamepads;
import cn.kycraft.lattice.client.input.GamepadState;

final class ControllerMonitor {
    private final Gamepads pads = Gamepads.glfw();

    void sample(boolean active) {
        for (GamepadState pad : pads.poll(active)) {
            if (pad.status() != GamepadState.Status.PRESENT) {
                System.out.println(pad.device().name() + " " + pad.status());
            }
            if (pad.pressed(GamepadState.Button.A)) {
                System.out.println(pad.leftStick().x() + " " + pad.rightTrigger());
            }
        }
    }
}
```

## Connection and focus

- A connection starts with `CONNECTED`, followed by `PRESENT`. Removal produces one `DISCONNECTED` reading with centered sticks, released triggers and release edges for held buttons.
- Track each connection by `device().connection()` within the poller. Slots can be reused and controllers of the same model can share a GUID. A GUID change in a slot reports the old disconnect before the new connection. A disconnect and reconnect with the same GUID in the same slot between polls appears as continuous input.
- Pass window focus and permission to accept input in the current context as `active`. Keep polling with `false` while inactive. Upon connection or focus gain, each button, stick and trigger activates independently after it returns to rest.
- The host manages GLFW events, mappings and callbacks. Stop polling before GLFW shutdown and discard the poller to release its state.

## Readings

`down` reports a held button. `pressed` and `released` apply to the poll that observed a change. Both sticks use positive right and down, limited to the unit circle. Trigger travel runs from 0 at rest to 1 at full pressure. `Gamepads.glfw(0.15f, 0.05f)` uses the default radial stick and trigger dead zones. The remaining travel scales linearly to full range.

Devices with [GLFW gamepad mappings](https://www.glfw.org/docs/3.3/input_guide.html#gamepad) appear automatically. The host can register additional mappings with `glfwUpdateGamepadMappings` after initialization.

## Verification

```sh
./gradlew :modules:core:test --tests 'cn.kycraft.lattice.client.input.GamepadsTest'
./gradlew :modules:core:gamepadGlfwTest
```

The first command exercises buttons, axes, focus and device lifetimes with synthetic LWJGL gamepad states. The second runs GLFW in a separate desktop process and checks polling and callback ownership. The reported `mapped` count records the number of gamepads visible at the first poll.
