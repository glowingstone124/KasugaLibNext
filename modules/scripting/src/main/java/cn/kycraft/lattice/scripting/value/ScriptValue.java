package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

/** Base wrapper for a value owned by a script engine. */
public interface ScriptValue {
    /**
     * Converts this value to its script-language string representation.
     *
     * @return string representation
     * @throws ScriptException if conversion fails
     */
    public String asString() throws ScriptException;

    /**
     * Releases resources retained by this value.
     *
     * @throws ScriptException if release fails
     */
    public void close() throws ScriptException;

    /**
     * Creates an independent value wrapper when the engine supports cloning.
     *
     * @return cloned value wrapper
     * @throws ScriptException if cloning fails
     */
    public ScriptValue cloneValue() throws ScriptException;

    /**
     * This value's truthiness under <em>its own language's</em> rules.
     *
     * <p>Truthiness is not universal: JavaScript treats every non-empty string as true and every
     * object as true, while Python additionally treats empty containers ({@code []}, {@code {}},
     * {@code set()}, {@code ()}) and {@code None} as false, and treats {@code "false"} as true.
     * The default implementation here is the JavaScript rule, which is what the first engine
     * (Javet/V8) needs; engines whose language differs override it on their value types.
     *
     * <p>Callers should go through {@link ScriptValues#isTrue(ScriptValue)} rather than calling this
     * directly, so that a {@code null} value is handled uniformly.
     *
     * @return whether this value is truthy under the engine's rules
     * @throws ScriptException if the engine cannot inspect the value
     */
    default boolean isTrue() throws ScriptException {
        return ScriptValues.javascriptTruthy(this);
    }
}
