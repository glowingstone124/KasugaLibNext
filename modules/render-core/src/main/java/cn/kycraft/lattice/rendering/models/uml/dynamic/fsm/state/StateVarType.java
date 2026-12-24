package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A data-driven state value type keyed by its serialization token. The catalog starts with booleans, integers, floats, strings and three-component vectors; additional entries can be installed with {@link #register}.
 * @param <T> Java value type
 * @param token name used by definitions to select the type
 * @param type runtime value class used by class-based lookup
 * @param codec value encoder and decoder
 */
public record StateVarType<T>(String token, Class<T> type, Codec<T> codec) {

    /**
     * Catalog entry for token {@code bool}, backed by the boolean codec.
     */
    public static final StateVarType<Boolean> BOOL = new StateVarType<>("bool", Boolean.class, Codec.BOOL);
    /**
     * Catalog entry for token {@code int}, backed by the integer codec.
     */
    public static final StateVarType<Integer> INT = new StateVarType<>("int", Integer.class, Codec.INT);
    /**
     * Catalog entry for token {@code float}, backed by the floating-point codec.
     */
    public static final StateVarType<Float> FLOAT = new StateVarType<>("float", Float.class, Codec.FLOAT);
    /**
     * Catalog entry for token {@code string}, backed by the string codec.
     */
    public static final StateVarType<String> STRING = new StateVarType<>("string", String.class, Codec.STRING);
    /**
     * Catalog entry for token {@code vec3}. Its codec reads and writes exactly three floats in x, y, z order.
     */
    public static final StateVarType<Vector3f> VEC3 = new StateVarType<>("vec3", Vector3f.class, vec3Codec());

    private static final Map<String, StateVarType<?>> BY_TOKEN = buildCatalog();

    private static Codec<Vector3f> vec3Codec() {
        return Codec.FLOAT.listOf().comapFlatMap(
                list -> list.size() == 3
                        ? DataResult.success(new Vector3f(list.get(0), list.get(1), list.get(2)))
                        : DataResult.error(() -> "vec3 expects 3 floats, got " + list.size()),
                value -> List.of(value.x, value.y, value.z)
        );
    }

    private static Map<String, StateVarType<?>> buildCatalog() {
        Map<String, StateVarType<?>> map = new ConcurrentHashMap<>();
        map.put(BOOL.token(), BOOL);
        map.put(INT.token(), INT);
        map.put(FLOAT.token(), FLOAT);
        map.put(STRING.token(), STRING);
        map.put(VEC3.token(), VEC3);
        return map;
    }

    /**
     * Installs a catalog entry, replacing any previous descriptor under the same token.
     * @param type descriptor to publish
     */
    public static void register(StateVarType<?> type) {
        BY_TOKEN.put(type.token(), type);
    }

    /**
     * Looks up a serialized type name in the current catalog.
     * @param token registered type name
     * @return the descriptor currently registered under the token
     * @throws IllegalArgumentException if the token is unknown
     */
    public static StateVarType<?> byToken(String token) {
        StateVarType<?> type = BY_TOKEN.get(token);
        if (type == null) {
            throw new IllegalArgumentException("unknown state var type: " + token + "; valid: " + BY_TOKEN.keySet());
        }
        return type;
    }

    /**
     * Finds the first current entry whose declared class equals the supplied class. When several tokens have the same class, iteration determines the result.
     * @param type exact value class to look up
     * @return a matching descriptor, or {@code null} if none is registered
     */
    public static StateVarType<?> byClass(Class<?> type) {
        for (StateVarType<?> candidate : BY_TOKEN.values()) {
            if (candidate.type().equals(type)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Exposes the live values view of the token index. Later registrations appear in the view, and removals through the view remove catalog entries.
     * @return currently registered type descriptors
     */
    public static Collection<StateVarType<?>> all() {
        return BY_TOKEN.values();
    }

    /**
     * Returns the standard zero for the built-in descriptor instances: false, numeric zero, the empty string, or a fresh zero vector. Other descriptor instances have no built-in default, even when they carry the same token.
     * @return the built-in zero, or {@code null} for another descriptor
     */
    @SuppressWarnings("unchecked")
    public T zeroDefault() {
        Object value;
        if (this == BOOL) {
            value = Boolean.FALSE;
        } else if (this == INT) {
            value = 0;
        } else if (this == FLOAT) {
            value = 0f;
        } else if (this == STRING) {
            value = "";
        } else if (this == VEC3) {
            value = new Vector3f();
        } else {
            value = null;
        }
        return (T) value;
    }
}
