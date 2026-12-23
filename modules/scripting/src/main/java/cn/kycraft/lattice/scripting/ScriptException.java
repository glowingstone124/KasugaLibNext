package cn.kycraft.lattice.scripting;

/** Checked failure raised by a script engine or script value operation. */
public class ScriptException extends Exception {
    /**
     * Wraps an engine exception.
     *
     * @param e underlying exception
     */
    public ScriptException(Exception e) {
        super(e);
    }

    /**
     * Creates an exception with a message.
     *
     * @param s failure message
     */
    public ScriptException(String s) {
        super(s);
    }
}
