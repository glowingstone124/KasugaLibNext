package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.utils.json.JsonFieldPolicy.NonNullFields;
import cn.kycraft.lattice.registration.data_driven.state.StatePropertySet;

import javax.annotation.Nullable;

/**
 * JSON definition for a registered block and its optional item and state properties.
 *
 * @param id block resource id
 * @param type registered block factory type
 * @param registryGroup parent registry group id
 * @param properties block properties
 * @param itemProperties item properties
 * @param params factory-specific parameters
 * @param stateProperties optional state-property declarations
 */
@NonNullFields
public record BlockDef(String id, String type, String registryGroup, JsonObject properties, JsonObject itemProperties,
                       @Nullable JsonObject params, @Nullable StatePropertySet stateProperties) {
    /**
     * Creates a block definition without explicit state properties.
     *
     * @param id block resource id
     * @param type registered block factory type
     * @param registryGroup parent registry group id
     * @param properties block properties
     * @param itemProperties item properties
     * @param params factory-specific parameters
     */
    public BlockDef(String id, String type, String registryGroup, JsonObject properties, JsonObject itemProperties,
                    @Nullable JsonObject params) {
        this(id, type, registryGroup, properties, itemProperties, params, null);
    }
}
