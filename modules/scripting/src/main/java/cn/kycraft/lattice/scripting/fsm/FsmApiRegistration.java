package cn.kycraft.lattice.scripting.fsm;

import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptEngineType;

/**
 * Installs the engine-aware {@code Animator} and {@code AnimatorBuilder} globals on a script engine
 * type. Hosts that offer automatic advancement also register {@link FsmAutoTickModule#FACTORY} in their
 * built-in module registry.
 */
public final class FsmApiRegistration {

    private FsmApiRegistration() {}

    /**
     * Installs the Animator globals on an engine type builder.
     *
     * @param builder engine type builder to extend
     * @param <T> script engine type
     * @return the supplied builder
     */
    public static <T extends ScriptEngine> ScriptEngineType.Builder<T> install(ScriptEngineType.Builder<T> builder) {
        // Engine-aware suppliers: AnimatorApi/AnimatorBuilderApi capture the engine back-reference so they
        // can wrap Java objects (StateContext) into ScriptValues when invoking JS callbacks. Explicit
        // lambdas (not ctor references) avoid Supplier/Function overload ambiguity.
        return builder
                .addGlobalApi("Animator", engine -> new AnimatorApi(engine))
                .addGlobalApi("AnimatorBuilder", engine -> new AnimatorBuilderApi(engine));
    }
}
