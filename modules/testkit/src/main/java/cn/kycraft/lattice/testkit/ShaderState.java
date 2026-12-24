package cn.kycraft.lattice.testkit;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable snapshot of the optional Iris shader state for one client.
 * Use {@link TestShaders#state()} to read a fresh snapshot.
 *
 * @param available whether the Iris API is available to the client
 * @param enabled the shader-enabled flag from the Iris configuration, or {@code false} in the unavailable state
 * @param packName current pack name reported by Iris, or {@code null} when no name can be read
 */
public record ShaderState(boolean available, boolean enabled, String packName) {
    /**
     * Represents the result returned when Iris is not present in this test runtime.
     *
     * @return a snapshot with both flags set to {@code false} and a {@code null} pack name
     */
    public static ShaderState unavailable() {
        return new ShaderState(false, false, null);
    }

    /**
     * Builds the JSON-safe representation used in step expected/actual values.
     *
     * @return a fresh map containing {@code available}, {@code enabled}, and {@code packName},
     *         in that order, including the pack-name entry when its value is {@code null}
     */
    public Object toJsonValue() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("available", available);
        value.put("enabled", enabled);
        value.put("packName", packName);
        return value;
    }
}
