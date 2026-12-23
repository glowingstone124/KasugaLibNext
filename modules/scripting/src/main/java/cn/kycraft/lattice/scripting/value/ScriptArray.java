package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

/** Script value that exposes indexed elements. */
public interface ScriptArray extends ScriptValue {
    /**
     * Materializes all elements in this array.
     *
     * @return array elements
     * @throws ScriptException if the array cannot be read
     */
    public ScriptValue[] asArray() throws ScriptException;

    /**
     * Materializes at most the requested number of elements.
     *
     * @param maximumLength maximum number of elements allowed
     * @return materialized array elements
     * @throws ScriptException if the array cannot be read
     * @throws IllegalArgumentException if the array exceeds {@code maximumLength}
     */
    default ScriptValue[] asArray(int maximumLength) throws ScriptException {
        ScriptValue[] values = asArray();
        if (values.length <= maximumLength) return values;
        IllegalArgumentException failure = new IllegalArgumentException("Script array exceeds " + maximumLength + " elements");
        for (ScriptValue value : values) {
            if (value == null) continue;
            try { value.close(); }
            catch (ScriptException cleanup) { failure.addSuppressed(cleanup); }
        }
        throw failure;
    }

    /**
     * Creates an independent array wrapper.
     *
     * @return cloned array wrapper
     * @throws ScriptException if cloning fails
     */
    @Override
    ScriptArray cloneValue() throws ScriptException;
}
