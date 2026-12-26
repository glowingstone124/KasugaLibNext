package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

/** Identifies a script value whose lifetime can be pinned by a script. */
public interface ScriptReference {
    /**
     * Pins the referenced value.
     *
     * @throws ScriptException if the value cannot be pinned
     */
    public void pin() throws ScriptException;
    /**
     * Removes one pin from the referenced value.
     *
     * @throws ScriptException if the pin cannot be removed
     */
    public void removePin() throws ScriptException;

    /**
     * Pins a value when it implements this reference contract.
     *
     * @param maybeReference the value to inspect
     * @throws ScriptException if the value cannot be pinned
     */
    public static void pinFor(ScriptValue maybeReference) throws ScriptException {
        if(maybeReference instanceof ScriptReference reference) {
            reference.pin();
        }
    }

    /**
     * Removes a pin when a value implements this reference contract.
     *
     * @param maybeReference the value to inspect
     * @throws ScriptException if the pin cannot be removed
     */
    public static void removePinFor(ScriptValue maybeReference) throws ScriptException {
        if(maybeReference instanceof ScriptReference reference) {
            reference.removePin();
        }
    }
}
