package cn.kycraft.lattice.scripting.fsm;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.FsmMachines;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.FsmRegistries;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.StateMachine;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.module.ScriptModule;
import cn.kycraft.lattice.scripting.module.ScriptModuleFactory;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptReference;
import org.slf4j.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Advances enrolled global scripting machines on the engine’s module tick. Each handle has separate
 * optional slots for an after-tick function and a version-change function. Auto-tick looks up the
 * current machine by handle at each tick; release a handle’s enrollment when it is no longer needed.
 * The module manages its own pinned callback clones.
 */
public final class FsmAutoTickModule implements ScriptModule {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Per-engine registry so {@link AnimatorApi} can reach its own engine's hub. */
    private static final Map<ScriptEngine, FsmAutoTickModule> BY_ENGINE = new ConcurrentHashMap<>();

    /** Factory for the per-engine FSM auto-tick module. */
    public static final ScriptModuleFactory<FsmAutoTickModule> FACTORY = new ScriptModuleFactory<>() {
        @Override
        public String name() {
            return "lattice:fsm_autotick";
        }

        @Override
        public FsmAutoTickModule create(ScriptEngine engine) {
            return new FsmAutoTickModule(engine);
        }
    };

    private final ScriptEngine engine;
    private final FsmMachines machines;
    private final Map<Integer, Entry> entries = new ConcurrentHashMap<>();
    private volatile boolean closed = false;

    private FsmAutoTickModule(ScriptEngine engine) {
        this.engine = engine;
        this.machines = FsmRegistries.GLOBAL.machines();
        BY_ENGINE.put(engine, this);
    }

    /**
     * Returns the hub bound to an engine.
     *
     * @param engine script engine
     * @return the engine's hub, or {@code null} when none is registered
     */
    public static FsmAutoTickModule forEngine(ScriptEngine engine) {
        return BY_ENGINE.get(engine);
    }

    /**
     * Registers or unregisters a handle for per-tick advancement without callbacks.
     *
     * @param handle scripting machine handle
     * @param on whether the handle should be advanced automatically
     */
    public void setAutoTick(int handle, boolean on) {
        if (closed) {
            return;
        }
        if (on) {
            entries.computeIfAbsent(handle, Entry::new);
        } else {
            remove(handle);
        }
    }

    /**
     * Attaches a no-argument callback that runs after each advance and enables auto-tick.
     *
     * @param handle scripting machine handle
     * @param callback callback invoked after each advance
     */
    public void setOnTick(int handle, ScriptFunction callback) {
        if (closed) {
            return;
        }
        Entry entry = entries.computeIfAbsent(handle, Entry::new);
        ScriptFunction previous = entry.onTick;
        entry.onTick = cloneAndPin(callback);
        unpinAndClose(previous);
    }

    /**
     * Attach a no-arg {@code onStateChanged} callback (runs after an advance that bumped the machine's
     * version — an active-state or cross-fade change). Enables auto-tick for the handle.
     *
     * @param handle scripting machine handle
     * @param callback callback invoked after an active-state change
     */
    public void setOnStateChanged(int handle, ScriptFunction callback) {
        if (closed) {
            return;
        }
        Entry entry = entries.computeIfAbsent(handle, Entry::new);
        ScriptFunction previous = entry.onStateChanged;
        entry.onStateChanged = cloneAndPin(callback);
        unpinAndClose(previous);
    }

    /**
     * Drops a handle's entry and releases its callbacks.
     *
     * @param handle scripting machine handle
     */
    public void remove(int handle) {
        Entry removed = entries.remove(handle);
        if (removed != null) {
            unpinAndClose(removed.onTick);
            unpinAndClose(removed.onStateChanged);
        }
    }

    /**
     * Completes module initialization. The factory has already made the hub discoverable; enrollment
     * starts through the control API.
     */
    @Override
    public void init() {
        // no-op
    }

    /**
     * For each entry that resolves to a live global machine, attempts one normal tick, invokes its
     * after-tick function, then tests its version for the change callback. A machine exception is
     * logged and leaves the callback phase in place. A callback exception is logged so other entries
     * can still run.
     */
    @Override
    public void tick() {
        if (closed) {
            return;
        }
        for (Entry entry : entries.values()) {
            StateMachine<?> machine = machines.resolve(entry.handle);
            if (machine == null) {
                continue;
            }
            int versionBefore = machine.version();
            try {
                machine.tick();
            } catch (Exception e) {
                LOGGER.warn("FSM auto-tick for handle {} threw; one tick skipped", entry.handle, e);
            }
            if (entry.onTick != null) {
                invoke(entry.onTick, entry.handle, "onTick");
            }
            if (entry.onStateChanged != null && machine.version() != versionBefore) {
                invoke(entry.onStateChanged, entry.handle, "onStateChanged");
            }
        }
    }

    /**
     * Disables further enrollments and ticks, detaches this engine’s lookup entry, and releases the
     * enrolled callback clones. The global machine handles retain their own lifecycle.
     */
    @Override
    public void close() {
        closed = true;
        BY_ENGINE.remove(engine);
        for (Entry entry : entries.values()) {
            unpinAndClose(entry.onTick);
            unpinAndClose(entry.onStateChanged);
        }
        entries.clear();
    }

    private static void invoke(ScriptFunction callback, int handle, String label) {
        try {
            callback.executeVoid();
        } catch (Exception e) {
            LOGGER.warn("FSM {} callback for handle {} threw; swallowed", label, handle, e);
        }
    }

    private static ScriptFunction cloneAndPin(ScriptFunction callback) {
        try {
            ScriptFunction clone = (ScriptFunction) callback.cloneValue();
            ScriptReference.pinFor(clone);
            return clone;
        } catch (ScriptException e) {
            throw new IllegalArgumentException("Failed to pin FSM callback", e);
        }
    }

    private static void unpinAndClose(ScriptFunction callback) {
        if (callback == null) {
            return;
        }
        try {
            ScriptReference.removePinFor(callback);
        } catch (Exception ignored) {
            // ignore
        }
        try {
            callback.close();
        } catch (Exception ignored) {
            // ignore
        }
    }

    /** Per-handle state: optional no-arg onTick + onStateChanged JS callbacks. */
    private static final class Entry {
        final int handle;
        ScriptFunction onTick;
        ScriptFunction onStateChanged;

        Entry(int handle) {
            this.handle = handle;
        }
    }
}
