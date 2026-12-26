package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

/** Script value that can be invoked as a function. */
public interface ScriptFunction extends ScriptValue {
    /**
     * Executes the function and returns its result.
     *
     * @param arguments function arguments
     * @return function result
     * @throws ScriptException if execution fails
     */
    public ScriptValue execute(ScriptValue ...arguments) throws ScriptException;
    /**
     * Executes the function and discards its result.
     *
     * @param arguments function arguments
     * @throws ScriptException if execution fails
     */
    public void executeVoid(ScriptValue ...arguments) throws ScriptException;

    /**
     * Creates an independent function wrapper.
     *
     * @return cloned function wrapper
     * @throws ScriptException if cloning fails
     */
    @Override
    ScriptFunction cloneValue() throws ScriptException;
}
