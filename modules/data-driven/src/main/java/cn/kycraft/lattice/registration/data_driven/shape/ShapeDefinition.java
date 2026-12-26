package cn.kycraft.lattice.registration.data_driven.shape;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Objects;

/**
 * Raw data-driven shape definition. Structural and semantic validation happens in
 * {@link ShapeDomainCompiler}, which can preserve the original JSON Pointer for diagnostics.
 *
 * @param json raw shape JSON object
 */
public record ShapeDefinition(JsonObject json) {
    /** Copies and validates the raw shape object. */
    public ShapeDefinition {
        Objects.requireNonNull(json, "json");
        json = json.deepCopy();
    }

    /**
     * Returns one raw member value.
     *
     * @param memberName JSON member name
     * @return member value, or {@code null} when absent
     */
    public JsonElement get(String memberName) {
        return json.get(memberName);
    }

    /**
     * Tests whether a raw member exists.
     *
     * @param memberName JSON member name
     * @return whether the member exists
     */
    public boolean has(String memberName) {
        return json.has(memberName);
    }
}
