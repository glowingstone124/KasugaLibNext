package cn.kycraft.lattice.rendering.models.mc.compat.voxy;

import net.minecraft.client.renderer.LevelRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Voxy terrain depth before conversion to the vanilla far plane. Request it on the render
 * thread before terrain and sample it after cutout in the same view. Depth values at either
 * endpoint are reserved for empty or masked pixels.
 *
 * @param texture borrowed 2D depth texture owned by Voxy, valid until the next terrain pass,
 *                renderer reload or end of this frame
 * @param inverseViewProjection transforms homogeneous clip positions to camera-relative world
 *                              positions in blocks after division by W
 * @param zeroToOne true for clip Z in [0,1], false for [-1,1]. The matrix includes reversed Z.
 */
@EventBusSubscriber(modid = "lattice", value = Dist.CLIENT)
public record VoxyTerrainDepth(int texture, Matrix4fc inverseViewProjection, boolean zeroToOne) {
    private static Object requested;
    private static VoxyTerrainDepth current;

    /** Requests the next standard Voxy pass for the renderer's active viewport in the current frame.
     * A new request replaces the previous one. Call on the render thread before terrain. */
    public static void request(LevelRenderer renderer) {
        requestViewport(VoxyCompat.viewport(renderer));
    }

    static void requestViewport(Object viewport) {
        requested = viewport;
        current = null;
    }

    /** Returns depth for the requested viewport after terrain, or null when this view has no
     * supported Voxy pass. Consume it on the render thread before switching views. */
    public static @Nullable VoxyTerrainDepth get(LevelRenderer renderer) {
        return current == null ? null : forViewport(VoxyCompat.viewport(renderer));
    }

    static VoxyTerrainDepth forViewport(Object viewport) {
        return viewport == requested ? current : null;
    }

    @SubscribeEvent
    static void endFrame(RenderFrameEvent.Post event) {
        requestViewport(null);
    }

    /** Receives the completed standard Voxy pass from the optional client mixin. */
    @ApiStatus.Internal
    public static void capture(Object pipeline, Object viewport) {
        current = null;
        if (viewport == null || requested != viewport || pipeline == null) return;
        Access access = ACCESS.get(pipeline.getClass()).orElse(null);
        Field matrix = MVP.get(viewport.getClass()).orElse(null);
        if (access == null || matrix == null) return;
        try {
            Object framebuffer = access.fb.get(pipeline);
            Object properties = access.properties.get(pipeline);
            if (framebuffer == null || properties == null) return;
            Object depth = access.getDepth.invoke(framebuffer);
            if (depth == null) return;
            int texture = access.id.getInt(depth);
            if (texture <= 0) return;
            if (!(matrix.get(viewport) instanceof Matrix4fc mvp)) return;
            Matrix4f inverse = new Matrix4f(mvp).invert();
            if (!inverse.isFinite()) return;
            if (!(access.zeroToOne.invoke(properties) instanceof Boolean zeroToOne)) return;
            current = new VoxyTerrainDepth(texture, inverse, zeroToOne);
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError ignored) {
            // A port can change the viewport or detach its buffers during a reload.
        }
    }

    // Cache only the public API shape. Voxy replaces its texture and matrices on resize or reload.
    private static final ClassValue<Optional<Field>> MVP = new ClassValue<>() {
        @Override protected Optional<Field> computeValue(Class<?> viewport) {
            try {
                return Optional.of(viewport.getField("MVP"));
            } catch (NoSuchFieldException | LinkageError ignored) {
                return Optional.empty();
            }
        }
    };

    private record Access(Field fb, Method getDepth, Field id, Field properties, Method zeroToOne) {}
    private static final ClassValue<Optional<Access>> ACCESS = new ClassValue<>() {
        @Override protected Optional<Access> computeValue(Class<?> pipeline) {
            try {
                Field fb = pipeline.getField("fb");
                Method depth = fb.getType().getMethod("getDepthTex");
                Field id = depth.getReturnType().getField("id");
                Field properties = pipeline.getField("properties");
                Method zeroToOne = properties.getType().getMethod("isZero2One");
                return Optional.of(new Access(fb, depth, id, properties, zeroToOne));
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return Optional.empty();
            }
        }
    };
}
