package cn.kycraft.lattice.client.input;

import cn.kycraft.lattice.client.input.GamepadState.Device;
import cn.kycraft.lattice.client.input.GamepadState.Status;
import cn.kycraft.lattice.client.input.GamepadState.Stick;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.glfw.GLFW.GLFW_JOYSTICK_LAST;

/**
 * Pull-based client input. Create one poller after GLFW initialization and poll it on
 * the client main thread after event processing. Share the returned snapshots between
 * consumers that need the same button edges. Each poller tracks its own history.
 *
 * <p>The host owns GLFW, event processing, callbacks and action bindings. Stop polling
 * before GLFW shutdown. Dropping this object releases its Java-managed state.</p>
 */
public final class Gamepads {
    private final Thread owner = Thread.currentThread();
    private final Source source;
    private final float stickDeadZone;
    private final float triggerDeadZone;
    private final Slot[] slots = new Slot[GLFW_JOYSTICK_LAST + 1];
    private final Sample sample = new Sample();
    private final ArrayList<GamepadState> readings = new ArrayList<>();
    private List<GamepadState> previous = List.of();
    private long connections;

    /**
     * Uses a radial stick dead zone of 0.15 and a trigger dead zone of 0.05.
     * @return a new poller for GLFW's mapped controllers on the client main thread
     */
    public static Gamepads glfw() {
        return glfw(.15f, .05f);
    }

    /**
     * Builds a poller on the client main thread. Each axis group is rescaled from
     * the edge of its dead zone to full travel. Stick direction is preserved.
     *
     * @param stickDeadZone radius of the neutral circle in [0, 1)
     * @param triggerDeadZone fraction of released travel to ignore in [0, 1)
     * @return an independent poller using the host's GLFW mappings
     * @throws IllegalArgumentException if either dead zone is outside [0, 1) or non-finite
     */
    public static Gamepads glfw(float stickDeadZone, float triggerDeadZone) {
        return new Gamepads(new GlfwGamepadSource(), stickDeadZone, triggerDeadZone);
    }

    Gamepads(Source source, float stickDeadZone, float triggerDeadZone) {
        this.source = source;
        this.stickDeadZone = deadZone(stickDeadZone);
        this.triggerDeadZone = deadZone(triggerDeadZone);
    }

    private static float deadZone(float value) {
        if (!(value >= 0 && value < 1)) throw new IllegalArgumentException("Expected a dead zone in [0, 1)");
        return value;
    }

    /**
     * Reads all mapped controllers in slot order. A removed device appears neutral
     * for one poll with {@link Status#DISCONNECTED}. A change of GUID in a reused
     * slot yields the old disconnect before the new connection. A connection must
     * be visible during a poll to be detected.
     *
     * <p>Call also while inactive. Losing focus releases all held buttons once.
     * On connection or focus gain each stick, trigger and button must be observed
     * at rest before it can become active, independently of the other controls.</p>
     *
     * @param active true when the client accepts input for the current context
     * @return immutable readings for this poll, reusable until the consumer discards them
     * @throws IllegalStateException when called from a thread other than the creator
     */
    public List<GamepadState> poll(boolean active) {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Poll gamepads on their creating thread");
        readings.clear();
        for (int index = 0; index < slots.length; index++) {
            Slot slot = slots[index];
            String guid = source.read(index, sample);
            if (slot != null && !slot.device.guid().equals(guid)) {
                readings.add(slot.disconnect());
                slots[index] = null;
                slot = null;
            }
            if (guid == null) continue;
            if (slot == null) {
                Device device = new Device(index, ++connections, source.name(index), guid);
                slot = new Slot(device);
                slots[index] = slot;
            }
            readings.add(slot.update(active));
        }
        if (!sameReadings()) previous = List.copyOf(readings);
        return previous;
    }

    private boolean sameReadings() {
        if (readings.size() != previous.size()) return false;
        for (int i = 0; i < readings.size(); i++) {
            if (readings.get(i) != previous.get(i)) return false;
        }
        return true;
    }

    private Stick stick(float x, float y, Stick previous) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return Stick.CENTER;
        x = Math.clamp(x, -1f, 1f);
        y = Math.clamp(y, -1f, 1f);
        float radius = (float) Math.sqrt(x*x + y*y);
        if (radius <= stickDeadZone) return Stick.CENTER;
        float scale = (Math.min(radius, 1) - stickDeadZone) / ((1 - stickDeadZone) * radius);
        x *= scale;
        y *= scale;
        if (previous.x() == x && previous.y() == y) return previous;
        return new Stick(x, y);
    }

    private float trigger(float axis) {
        if (!Float.isFinite(axis)) return 0;
        float travel = (axis + 1) * .5f;
        return Math.clamp((travel - triggerDeadZone) / (1 - triggerDeadZone), 0f, 1f);
    }

    private final class Slot {
        private final Device device;
        private GamepadState last;
        private int blocked = -1;
        private boolean leftReady, rightReady, leftTriggerReady, rightTriggerReady;

        private Slot(Device device) {
            this.device = device;
        }

        private GamepadState update(boolean active) {
            Stick left = stick(sample.leftX, sample.leftY, last == null ? Stick.CENTER : last.leftStick());
            Stick right = stick(sample.rightX, sample.rightY, last == null ? Stick.CENTER : last.rightStick());
            float lt = trigger(sample.leftTrigger);
            float rt = trigger(sample.rightTrigger);
            leftReady = active && (leftReady || atRest(left, sample.leftX, sample.leftY));
            rightReady = active && (rightReady || atRest(right, sample.rightX, sample.rightY));
            leftTriggerReady = active && (leftTriggerReady || (lt == 0 && Float.isFinite(sample.leftTrigger)));
            rightTriggerReady = active && (rightTriggerReady || (rt == 0 && Float.isFinite(sample.rightTrigger)));
            blocked = active ? blocked & sample.buttons : -1;
            return reading(last == null ? Status.CONNECTED : Status.PRESENT,
                    leftReady ? left : Stick.CENTER, rightReady ? right : Stick.CENTER,
                    leftTriggerReady ? lt : 0, rightTriggerReady ? rt : 0, sample.buttons & ~blocked);
        }

        private boolean atRest(Stick stick, float x, float y) {
            return stick == Stick.CENTER && Float.isFinite(x) && Float.isFinite(y);
        }

        private GamepadState disconnect() {
            return reading(Status.DISCONNECTED, Stick.CENTER, Stick.CENTER, 0, 0, 0);
        }

        private GamepadState reading(Status status, Stick left, Stick right, float lt, float rt, int buttons) {
            int changed = last == null ? 0 : last.buttons() ^ buttons;
            if (last != null && last.status() == status && !last.hasEdges() && changed == 0
                    && left == last.leftStick() && right == last.rightStick()
                    && lt == last.leftTrigger() && rt == last.rightTrigger()) return last;
            last = new GamepadState(device, status, left, right, lt, rt, buttons, changed);
            return last;
        }
    }

    // The source fills one reusable buffer for each successful read. It returns
    // the mapping GUID or null for a missing or unmapped device.
    interface Source {
        String read(int slot, Sample target);
        String name(int slot);
    }

    static final class Sample {
        float leftX, leftY, rightX, rightY;
        float leftTrigger, rightTrigger;
        int buttons;
    }
}
