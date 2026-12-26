package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

/** Script value backed by a primitive or scalar host value. */
public interface ScriptPrimitive extends ScriptValue {
    /**
     * Converts the value to a double.
     *
     * @return numeric value
     * @throws ScriptException if conversion fails
     */
    public double asDouble() throws ScriptException;
    /**
     * Converts the value to an int.
     *
     * @return numeric value
     * @throws ScriptException if conversion fails
     */
    public int asInt() throws ScriptException;
    /**
     * Converts the value to a long.
     *
     * @return numeric value
     * @throws ScriptException if conversion fails
     */
    public long asLong() throws ScriptException;
    /**
     * Converts the value to a short.
     *
     * @return numeric value
     * @throws ScriptException if conversion fails
     */
    public short asShort() throws ScriptException;
    /**
     * Converts the value to a byte.
     *
     * @return numeric value
     * @throws ScriptException if conversion fails
     */
    public byte asByte() throws ScriptException;

    /**
     * Returns the unwrapped host value.
     *
     * @return host value
     * @throws ScriptException if the value cannot be unwrapped
     */
    public Object getValue() throws ScriptException;
    /**
     * Creates an independent primitive wrapper.
     *
     * @return cloned primitive wrapper
     * @throws ScriptException if cloning fails
     */
    @Override
    ScriptPrimitive cloneValue() throws ScriptException;
}
