package cn.kycraft.lattice.utils;

import org.slf4j.Logger;

import java.util.HashMap;

/** Runs a callback once when a keyed value changes its hash code. */
public class ValueInspectionUtils {
    /** Shared value-inspection helper. */
    public static final ValueInspectionUtils INSTANCE = new ValueInspectionUtils();
    /** Last hash code observed for each key. */
    protected HashMap<String, Long> lastLoggedHashcode = new HashMap<>();
    /** Creates a value-inspection helper. */
    public ValueInspectionUtils() {}

    /**
     * Runs {@code debugger} when the value hash changes for {@code key}.
     *
     * @param key stable value identifier
     * @param value value whose hash code is inspected
     * @param debugger callback run after a change
     */
    public void print(String key, Object value, Runnable debugger) {
        long hashCode = value.hashCode();
        if(hashCode != lastLoggedHashcode.getOrDefault(key, 0L)) {
            debugger.run();
            lastLoggedHashcode.put(key, hashCode);
        }
    }
}
