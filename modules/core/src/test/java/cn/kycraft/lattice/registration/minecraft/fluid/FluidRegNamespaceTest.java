package cn.kycraft.lattice.registration.minecraft.fluid;

import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.stages.RegisterStageContext;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FluidRegNamespaceTest {
    @Test
    void sourceAndFlowingIdsInheritTheTypeNamespaceAndProperties() {
        Registry root = new Registry("test_fluids");
        root.withProperty(ResourceLocation.class, id -> id.withPrefix("liquids/"));
        FluidReg<BaseFlowingFluid.Source, BaseFlowingFluid.Flowing> fluid =
                new FluidReg<>("sample", "sample", "running_sample");
        root.accept(fluid);
        List<ResourceLocation> registered = new ArrayList<>();
        RegisterStageContext stage = new RegisterStageContext(null) {
            @Override
            public ResourceKey<?> getRegistryKey() {
                return Registries.FLUID;
            }

            @Override
            public <T> void register(ResourceKey<? extends net.minecraft.core.Registry<T>> key,
                                     ResourceLocation name, Supplier<T> factory) {
                assertEquals(Registries.FLUID, key);
                registered.add(name);
            }
        };
        fluid.register(new RegisterContext<>(RegistrationStage.REGISTER_EVENT, stage));
        assertEquals(ResourceLocation.parse("test_fluids:liquids/sample"), fluid.getSourceId());
        assertEquals(fluid.getFluidTypeReg().resolveId(), fluid.getSourceId());
        assertEquals(ResourceLocation.parse("test_fluids:liquids/running_sample"), fluid.getFlowingId());
        assertEquals(List.of(fluid.getSourceId(), fluid.getFlowingId()), registered);
    }
}
