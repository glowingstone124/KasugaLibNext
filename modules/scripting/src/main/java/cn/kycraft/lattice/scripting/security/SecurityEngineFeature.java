package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.feature.EngineFeature;

/** Engine feature that evaluates API security conditions. */
public class SecurityEngineFeature extends EngineFeature {

    private final SecurityConditionRegistry conditionRegistry = new SecurityConditionRegistry();
    private SecurityCheckCallback callback;

    /** Creates a security feature with an empty condition registry. */
    public SecurityEngineFeature() {}

    /**
     * Sets the optional global security callback.
     *
     * @param callback the callback to invoke after condition checks
     */
    public void setSecurityCheckCallback(SecurityCheckCallback callback) {
        this.callback = callback;
    }

    /**
     * Returns the condition registry used by this feature.
     *
     * @return the condition registry
     */
    public SecurityConditionRegistry getConditionRegistry() {
        return conditionRegistry;
    }

    /**
     * Checks whether an API invocation is allowed.
     *
     * @param engine the requesting script engine
     * @param api the API metadata and parameters
     * @return whether the invocation is allowed
     */
    public boolean check(ScriptEngine engine, Api api) {
        for (Class<? extends SecurityCheckCondition> condClass : api.conditions()) {
            SecurityCheckCondition condition = conditionRegistry.get(condClass);
            if (condition == null) return false;
            if (!condition.test(engine, api.parameters())) return false;
        }
        if (callback != null) {
            return callback.check(engine, api.parameters());
        }
        return true;
    }

    /** Builds security engine features. */
    public static class Builder extends EngineFeature.Builder<SecurityEngineFeature> {
        /** Creates a security feature builder. */
        public Builder() {}

        /**
         * Builds a security engine feature.
         *
         * @return a new security engine feature
         */
        @Override
        public SecurityEngineFeature build() {
            return new SecurityEngineFeature();
        }
    }
}
