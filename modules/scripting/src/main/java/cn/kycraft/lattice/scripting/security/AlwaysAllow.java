package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.ScriptEngine;

/** Security condition that permits every invocation. */
public class AlwaysAllow implements SecurityCheckCondition {
    /** Creates an unconditional allow condition. */
    public AlwaysAllow() {
    }

    /** Always returns {@code true}. */
    @Override
    public boolean test(ScriptEngine engine, Api.Parameters[] parameters) {
        return true;
    }
}
