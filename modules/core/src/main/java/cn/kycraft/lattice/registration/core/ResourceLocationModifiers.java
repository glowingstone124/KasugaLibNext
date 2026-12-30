package cn.kycraft.lattice.registration.core;

import cn.kycraft.lattice.registration.Reg;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;

public class ResourceLocationModifiers {
    public static ModifierType<ResourceLocation> ID = new ModifierType<>();

    protected static Function<Function<ResourceLocation, ResourceLocation>, Modifier<ResourceLocation>> ID_FUNC = Util.memoize((i)->{
        return new Modifier<ResourceLocation>() {
            @Override
            public ModifierType<ResourceLocation> getType() {
                return ID;
            }

            @Override
            public ResourceLocation transform(ResourceLocation originalValue) {
                return i.apply(originalValue);
            }
        };
    });

    public static Modifier<ResourceLocation> id(Function<ResourceLocation, ResourceLocation> function) {
        return ID_FUNC.apply(function);
    }

    public static Modifier<ResourceLocation> withNamespace(String namespace) {
        return id((loc)->ResourceLocation.fromNamespaceAndPath(namespace, loc.getPath()));
    }

    /**
     * Resolves an authored path after its registration tree has been assembled.
     * Inherited namespace and ID modifiers run before resource-location properties.
     *
     * @param owner the node that declares the entry
     * @param path the registry path without a namespace
     * @return the identifier to use for both the deferred holder and its registration
     */
    public static ResourceLocation resolve(Reg<?, ?> owner, String path) {
        ResourceLocation id = owner.transform(ID, ResourceLocation.withDefaultNamespace(path));
        return owner.applyProperties(ResourceLocation.class, id);
    }
}
