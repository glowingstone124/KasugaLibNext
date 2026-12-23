package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.ScriptEngine;

/** Evaluates whether a security condition allows an API call. */
@FunctionalInterface
public interface SecurityCheckCallback {
    /**
     * Evaluates a security check.
     *
     * @param engine the script engine requesting access
     * @param parameters the API parameters being checked
     * @return whether the call is allowed
     */
    boolean check(ScriptEngine engine, Api.Parameters[] parameters);
}
