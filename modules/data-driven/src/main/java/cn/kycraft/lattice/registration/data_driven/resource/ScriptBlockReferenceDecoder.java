package cn.kycraft.lattice.registration.data_driven.resource;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.identity.ResourceUri;
import cn.kycraft.lattice.core.resource.lifecycle.LogicalSide;
import cn.kycraft.lattice.core.resource.script.ScriptBlockRef;
import cn.kycraft.lattice.core.resource.script.ScriptReferenceCodec;
import java.util.function.Predicate;

/** Used only by handlers that explicitly declare a script-block field. */
public final class ScriptBlockReferenceDecoder {
    private ScriptBlockReferenceDecoder() {}

    /**
     * Decodes one script-block reference field.
     *
     * @param field JSON object containing the reference
     * @param jsonPointer pointer used in diagnostics
     * @param side logical side receiving the reference
     * @param visible predicate for visible resource URIs
     * @return decoded script-block reference
     */
    public static ScriptBlockRef decode(JsonObject field, String jsonPointer, LogicalSide side, Predicate<ResourceUri> visible) {
        return ScriptReferenceCodec.decode(field, jsonPointer, side, visible);
    }
}
