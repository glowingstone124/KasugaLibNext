package cn.kycraft.lattice.mixins.modelling;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Mixin invoker for constructing camera near-plane data. */
@Mixin(Camera.NearPlane.class)
public interface CameraNearPlaneAccessor {
    /**
     * Invokes the private camera near-plane constructor.
     *
     * @param forward forward plane vector
     * @param left left plane vector
     * @param up up plane vector
     * @return constructed near plane
     */
    @Invoker("<init>")
    static Camera.NearPlane lattice$create(Vec3 forward, Vec3 left, Vec3 up) {
        throw new AssertionError("Mixin not applied");
    }
}
