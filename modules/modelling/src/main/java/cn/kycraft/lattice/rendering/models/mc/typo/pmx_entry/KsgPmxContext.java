package cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.ContextData;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;

/**
 * Context type for the Minecraft PMX loader's serial callbacks. It carries no
 * per-frame state; decoded sections are retained by the loader.
 */
public class KsgPmxContext implements ContextData<KsgPmxContext> {
    /**
     * Finishes this context without modifying the stack or constructing geometry.
     *
     * @param context serial stack conducting the load
     */
    @Override
    public void build(SerialContext<KsgPmxContext> context) {

    }
}
