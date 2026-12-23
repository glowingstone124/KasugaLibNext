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
     * Creates a block registration with a data-defined state-property set.
     *
     * @param id registration path
     * @param params factory-specific parameters, or {@code null}
     * @param properties state properties to install
     * @return block registration
     */
    Reg<?, Block> create(String id, @Nullable JsonObject params, StatePropertySet properties);

    /** Creates a block registration with no additional state properties. */
    @Override
    default Reg<?, Block> create(String id, @Nullable JsonObject params) {
        return create(id, params, StatePropertySet.empty());
    }
}
