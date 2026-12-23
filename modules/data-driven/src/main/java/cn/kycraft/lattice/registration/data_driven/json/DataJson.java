package cn.kycraft.lattice.registration.data_driven.json;

import com.google.gson.Gson;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.state.StatePropertySet;
import cn.kycraft.lattice.utils.json.GsonBindings;

/** Typed resource bindings; factory-specific params remain an extensible JSON tree. */
public final class DataJson {
    /** Gson instance with data-driven state-property bindings installed. */
    public static final Gson GSON = GsonBindings.builder()
            .registerTypeAdapter(StatePropertySet.class, (JsonDeserializer<StatePropertySet>)
                    (json, type, context) -> StatePropertySet.parse(json))
            .create();
    private DataJson() {}

    /**
     * Extracts the optional creative-tab id from item metadata.
     *
     * @param properties item properties, or {@code null}
     * @return creative-tab id, or {@code null} when none is declared
     */
    public static String creativeTab(JsonObject properties) {
        return properties == null ? null : GSON.fromJson(properties, ItemMetadata.class).tab;
    }
    private static final class ItemMetadata { String tab; }
}
