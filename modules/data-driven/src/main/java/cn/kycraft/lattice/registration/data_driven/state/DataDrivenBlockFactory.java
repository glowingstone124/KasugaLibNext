package cn.kycraft.lattice.registration.data_driven.state;

import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import net.minecraft.world.level.block.Block;

/** Registration of the plain block factory shipped with data-driven. */
public final class DataDrivenBlockFactory {
    /** Factory type for a plain block with data-defined state and a default block item. */
    public static final String TYPE = "data_driven_block";

    private DataDrivenBlockFactory() {}

    /** Installs the built-in factory when the type is unclaimed; preserves an existing registration. */
    public static void registerIfAbsent() {
        if (!FactoryRegistry.contains(TYPE)) {
            FactoryRegistry.register(
                    TYPE,
                    (StatefulBlockFactory) (id, params, properties) -> create(id, properties),
                    true
            );
        }
    }

    @SuppressWarnings("unchecked")
    private static Reg<?, Block> create(String id, StatePropertySet properties) {
        return (Reg<?, Block>) (Reg<?, ?>) BlockReg.of(id, blockProperties ->
                StatePropertyContext.construct(properties, () -> new DataDrivenBlock(blockProperties)))
                .withDefaultBlockItem(id);
    }
}
