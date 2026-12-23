package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.utils.json.JsonFieldPolicy.NonNullFields;
import com.google.gson.annotations.SerializedName;

import javax.annotation.Nullable;

/**
 * JSON definition for a block entity attached to a registered block.
 *
 * @param beType block entity factory type
 * @param parentBlockId parent block id
 * @param params factory-specific parameters
 */
@NonNullFields
public record BlockEntityDef(@SerializedName("type") String beType, @SerializedName("_parent_block") String parentBlockId, @Nullable JsonObject params) {}
