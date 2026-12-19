package cn.kycraft.lattice.registration.data_driven.state;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import net.minecraft.world.level.block.Block;

import javax.annotation.Nullable;

/** Opt-in factory contract for block types that install data-defined state properties. */
@FunctionalInterface
public interface StatefulBlockFactory extends FactoryRegistry.BlockFactory {
    /**
     * Creates the registration for a block that installs the supplied state properties.
     * Install the properties while the Minecraft block constructs its state definition,
     * and apply their defaults when setting its initial state.
     *
     * @param id block registration identifier
     * @param params factory parameters, or {@code null} when absent
     * @param properties validated properties and defaults for this block
     * @return the block registration
     */
    Reg<?, Block> create(String id, @Nullable JsonObject params, StatePropertySet properties);

    /**
     * Creates a block registration with an empty data-defined property set.
     *
     * @param id block registration identifier
     * @param params factory parameters, or {@code null} when absent
     * @return the block registration
     */
    @Override
    default Reg<?, Block> create(String id, @Nullable JsonObject params) {
        return create(id, params, StatePropertySet.empty());
    }
}
