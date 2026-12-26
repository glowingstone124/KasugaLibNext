package cn.kycraft.lattice.content.document;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;

/**
 * Renders one typed component of a Lattice document item using the surrounding item
 * draw's buffer source, pose stack and lighting.
 *
 * @param <T> Java value type carried by the component
 */
public interface DocumentComponentRenderer<T> {

    /**
     * Draws this component in the document's current local coordinate space. Balance
     * any local pose-stack pushes so later components keep the surrounding document pose.
     *
     * @param componentValue value associated with the registered document component type
     * @param stack document item stack being rendered
     * @param bufferSource buffer source shared by the item draw
     * @param poseStack current document-space pose stack
     * @param light packed light value forwarded from the item renderer
     */
    public void render(T componentValue, ItemStack stack, MultiBufferSource bufferSource, PoseStack poseStack, int light);
}
