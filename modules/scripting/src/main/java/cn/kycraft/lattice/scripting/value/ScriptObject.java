package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

/** Script value that exposes named or keyed members. */
public interface ScriptObject extends ScriptValue {
    /**
     * Returns a member by script value key.
     *
     * @param key member key
     * @return member value
     * @throws ScriptException if the member cannot be read
     */
    public ScriptValue getMember(ScriptValue key) throws ScriptException;
    /**
     * Sets a member and returns the assigned value.
     *
     * @param key member key
     * @param member value to assign
     * @return assigned value
     * @throws ScriptException if the member cannot be written
     */
    public ScriptValue setMember(ScriptValue key, ScriptValue member) throws ScriptException;
    /**
     * Returns the object's enumerable keys.
     *
     * @return object keys
     * @throws ScriptException if keys cannot be read
     */
    public ScriptValue[] getObjectKeys() throws ScriptException;
    /**
     * Removes a member by key.
     *
     * @param key member key
     * @throws ScriptException if the member cannot be removed
     */
    public void remove(ScriptValue key) throws ScriptException;

    /**
     * Creates an independent object wrapper.
     *
     * @return cloned object wrapper
     * @throws ScriptException if cloning fails
     */
    @Override
    ScriptObject cloneValue() throws ScriptException;
}
