package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.ScriptEngine;

/** Predicate used to authorize access to a script-facing API member. */
public interface SecurityCheckCondition {
    /**
     * Tests whether the engine may access the annotated API member.
     *
     * @param engine script engine requesting access
     * @param parameters security parameters declared by the API member
     * @return whether access is allowed
     */
    boolean test(ScriptEngine engine, Api.Parameters[] parameters);
}
