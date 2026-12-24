package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.function.FsmFunctionLibrary;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVarRegistry;

/**
 * Composition root for the FSM registry layer: the five collaborators — {@link FsmDefinitions}
 * (definition bucket), {@link FsmMachines} (scripting instance/handle bucket), {@link StateVarRegistry}
 * (typed state vars), {@link FsmFunctionLibrary} (guards/actions) and {@link FsmAnimationClips}
 * (animation clip bucket) — created and wired together in one place, replacing the former trio of
 * independent {@code GLOBAL} singletons.
 *
 * <p>{@link #GLOBAL} is the single process-wide instance backing the resource loader, the sync layer
 * and the scripting API. The wiring done here: when a definition is invalidated (overwritten, removed
 * or cleared), its inline state vars are dropped from the {@link StateVarRegistry} — this keeps the
 * definition bucket itself dependency-free and scopes inline-var cleanup to registries that share a
 * composition root (see {@link #create()} for isolated instances in tests).
 */
public final class FsmRegistries {

    /** Process-wide shared instance — the single entry point the loader, sync layer and scripting API bind to. */
    public static final FsmRegistries GLOBAL = create();

    private final FsmDefinitions definitions;
    private final FsmMachines machines;
    private final StateVarRegistry vars;
    private final FsmFunctionLibrary functions;
    private final FsmAnimationClips clips;

    private FsmRegistries(FsmDefinitions definitions, FsmMachines machines, StateVarRegistry vars, FsmFunctionLibrary functions, FsmAnimationClips clips) {
        this.definitions = definitions;
        this.machines = machines;
        this.vars = vars;
        this.functions = functions;
        this.clips = clips;
    }

    /**
     * Create a fresh, fully-wired set of registries. Definition invalidations clear the owning
     * {@link StateVarRegistry}'s inline vars for the invalidated machine id.
     *
     * @return an independent set of registries with the definition-invalidation listener installed
     */
    public static FsmRegistries create() {
        FsmDefinitions definitions = new FsmDefinitions();
        StateVarRegistry vars = new StateVarRegistry();
        definitions.addListener(vars::clearForMachine);
        return new FsmRegistries(definitions, new FsmMachines(), vars, new FsmFunctionLibrary(), new FsmAnimationClips());
    }

    /**
     * Exposes the machine-definition registry for this composition root.
     *
     * @return the shared-in-this-root definition registry
     */
    public FsmDefinitions definitions() {
        return definitions;
    }

    /**
     * Exposes the instance and handle registry, separate from machine definitions.
     *
     * @return the instance registry owned by this root
     */
    public FsmMachines machines() {
        return machines;
    }

    /**
     * Exposes typed variable declarations. Definition invalidation clears variables owned inline by that machine id.
     *
     * @return this root’s variable registry
     */
    public StateVarRegistry vars() {
        return vars;
    }

    /**
     * Exposes the guard and action functions used when instantiating definitions.
     *
     * @return this root’s function library
     */
    public FsmFunctionLibrary functions() {
        return functions;
    }

    /**
     * Exposes animation clips independently of the machine-definition registry.
     *
     * @return this root’s clip registry
     */
    public FsmAnimationClips clips() {
        return clips;
    }
}
