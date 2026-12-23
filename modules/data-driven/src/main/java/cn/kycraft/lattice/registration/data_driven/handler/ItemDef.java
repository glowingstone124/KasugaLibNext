package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.utils.json.JsonFieldPolicy.NonNullFields;

import javax.annotation.Nullable;

/**
 * Describes one data-driven item registration.
 *
 * @param id item resource id
 * @param type registered item factory type
 * @param registryGroup optional registry-group id
 * @param properties item properties
 * @param params factory-specific parameters, or {@code null}
 */
@NonNullFields
public record ItemDef(
        String id,
        String type,
        String registryGroup,
        JsonObject properties,
        @Nullable JsonObject params
) {
}
