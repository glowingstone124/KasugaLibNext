package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.utils.json.JsonFieldPolicy.NonNullFields;

/**
 * Describes one named registry group and its inherited properties.
 *
 * @param id group id
 * @param parent parent group id, or {@code null} for the root group
 * @param properties inherited block properties
 * @param itemProperties inherited item properties
 */
@NonNullFields
public record RegistryGroupDef(
        String id,
        String parent,
        JsonObject properties,
        JsonObject itemProperties
) {
}
