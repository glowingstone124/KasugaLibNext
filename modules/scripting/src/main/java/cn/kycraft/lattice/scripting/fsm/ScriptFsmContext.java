package cn.kycraft.lattice.scripting.fsm;

import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.StateContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVar;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVarRegistry;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVarType;
import cn.kycraft.lattice.scripting.security.Api;

/**
 * The script-facing context handed to JS guards/actions. A thin {@code @Api}-annotated adapter over the
 * real {@link StateContext} (which lives in the modelling module and cannot be exported to JS directly —
 * the {@code @Api} marker is in this scripting module, and modelling must not depend on scripting).
 *
 * <p>JS receives this object (proxied by the engine) when a guard/action callback fires, so
 * {@code ctx.owner()}, {@code ctx.get("ns:speed")}, {@code ctx.trigger("ns:jump")} are all callable from
 * JS. Var access is by full id string ({@code "namespace:path"}), resolved against the shared
 * {@link StateVarRegistry}; values are coerced/boxed via {@link StateValueCoercer} the same way
 * {@link AnimatorApi} does it, so floats arrive as JS numbers, vec3 as {@code [x,y,z]} arrays, etc.
 *
 * <p>Owner identity is preserved: a JS object passed as the owner to {@code AnimatorBuilder.instantiate}
 * round-trips as the same underlying V8 object, so JS-side mutations stay visible to guards and writes
 * made through {@code ctx.owner()} propagate back.
 */
public final class ScriptFsmContext {

    private final StateContext<?> delegate;
    private final StateVarRegistry stateVars;

    /**
     * Creates a script-facing state context.
     *
     * @param delegate underlying state context
     * @param stateVars shared state variable registry
     */
    public ScriptFsmContext(StateContext<?> delegate, StateVarRegistry stateVars) {
        this.delegate = delegate;
        this.stateVars = stateVars;
    }

    /**
     * Returns the owning actor passed to {@code AnimatorBuilder.instantiate}.
     *
     * @return owning actor object
     */
    @Api
    public Object owner() {
        return delegate.owner();
    }

    /**
     * Tests whether this context is client-side.
     *
     * @return whether the context is client-side
     */
    @Api
    public boolean isClientSide() {
        return delegate.isClientSide();
    }

    /**
     * Returns ticks the active state has been running.
     *
     * @return elapsed ticks
     */
    @Api
    public int stateElapsedTicks() {
        return delegate.stateElapsedTicks();
    }

    /**
     * Returns the configured active-state duration.
     *
     * @return duration in ticks, or {@code -1} when unbounded
     */
    @Api
    public int stateDurationTicks() {
        return delegate.stateDurationTicks();
    }

    /**
     * Tests whether the current layer is locked.
     *
     * @return whether the layer is locked
     */
    @Api
    public boolean isLayerLocked() {
        return delegate.isLayerLocked();
    }

    //region typed value store (string-id access — the JS analog of StateContext.get/set)

    /**
     * Reads a typed variable by full id.
     *
     * @param varId variable id
     * @return variable value or default, or {@code null} when unknown
     */
    @Api
    public Object get(String varId) {
        StateVar<?> var = stateVars.resolve(varId);
        if (var == null) {
            return null;
        }
        return StateValueCoercer.box(readRaw(var));
    }

    /**
     * Tests whether a variable exists and has an explicit value.
     *
     * @param varId variable id
     * @return whether the variable is present and set
     */
    @Api
    public boolean has(String varId) {
        StateVar<?> var = stateVars.resolve(varId);
        return var != null && delegate.has(var);
    }

    /**
     * Validate and store {@code value} for {@code varId}. JS numbers arrive as Integer/Double and are
     * coerced to the var's type. No-op (returns) if the id is unknown or the value is not coerceable.
     *
     * @param varId variable id
     * @param value value to validate and store
     */
    @Api
    public void set(String varId, Object value) {
        StateVar<?> var = stateVars.resolve(varId);
        if (var == null) {
            return;
        }
        StateVarType<?> type = StateVarType.byClass(var.type());
        if (type == null) {
            return;
        }
        Object coerced = StateValueCoercer.coerce(type, value);
        if (coerced == null || !isValid(var, coerced)) {
            return;
        }
        writeRaw(var, coerced);
    }

    /**
     * Fires a tick-scoped ephemeral boolean trigger by id.
     *
     * @param triggerId trigger variable id
     */
    @Api
    public void trigger(String triggerId) {
        StateVar<Boolean> trigger = asBooleanVar(stateVars.resolve(triggerId));
        if (trigger != null) {
            delegate.trigger(trigger);
        }
    }

    /**
     * Tests whether a trigger is set during this tick.
     *
     * @param triggerId trigger variable id
     * @return whether the trigger is set
     */
    @Api
    public boolean isTriggered(String triggerId) {
        StateVar<Boolean> trigger = asBooleanVar(stateVars.resolve(triggerId));
        return trigger != null && delegate.isTriggered(trigger);
    }

    //endregion

    @SuppressWarnings("rawtypes")
    private static StateVar<Boolean> asBooleanVar(StateVar var) {
        return var != null && var.type() == Boolean.class ? (StateVar<Boolean>) var : null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object readRaw(StateVar var) {
        return delegate.get(var);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void writeRaw(StateVar var, Object value) {
        delegate.set(var, value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean isValid(StateVar var, Object value) {
        return var.isValid(value);
    }
}
