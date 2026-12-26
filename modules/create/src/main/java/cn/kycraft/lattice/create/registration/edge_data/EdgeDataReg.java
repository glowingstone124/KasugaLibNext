package cn.kycraft.lattice.create.registration.edge_data;

import cn.kycraft.lattice.create.content.train.graph.EdgeExtraPayload;
import cn.kycraft.lattice.create.content.train.graph.EdgeExtraPayloadRegistry;
import cn.kycraft.lattice.create.content.train.graph.EdgeExtraPayloadType;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.core.ResourceLocationModifiers;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A registration-tree entry that builds and registers one track-edge payload type during the normal registry event. ID modifiers on the entry and its ancestors apply to the feature key.
 *
 * @param <T> data attached to a track edge
 */
public class EdgeDataReg<T extends EdgeExtraPayload> extends Reg<EdgeDataReg<T>, EdgeExtraPayloadType<T>> {
    private final EdgeExtraPayloadType.Builder<T> entrySupplier;
    private final String id;
    private EdgeExtraPayloadType<T> entry;

    /**
     * Keeps the feature path and both callbacks for deferred registration.
     *
     * @param registrationKey unqualified resource path passed to the ID modifiers at registration
     * @param entrySupplier supplies the first value requested on an edge
     * @param reader restores a value from its saved inner compound
     */
    public EdgeDataReg(String registrationKey, Supplier<T> entrySupplier, Function<CompoundTag, T> reader) {
        super();
        this.id = registrationKey;
        this.entrySupplier = new EdgeExtraPayloadType.Builder<>(entrySupplier, reader);
    }

    /**
     * On the first matching register-event stage, builds the type and records it under the transformed feature ID. Further deliveries reuse the built entry.
     *
     * @param context current registration stage
     */
    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(RegistrationStage.REGISTER_EVENT, (ctx)->{
            if(entry == null){
                this.entry = entrySupplier.build();
                EdgeExtraPayloadRegistry.register(transform(ResourceLocationModifiers.ID, ResourceLocation.withDefaultNamespace(id)), entry);
            }
        });
    }

    /**
     * Returns the type built by this registration node.
     *
     * @return built factory and reader, or {@code null} before construction at the register-event stage
     */
    @Override
    public EdgeExtraPayloadType<T> getEntry() {
        return this.entry;
    }
}
