package cn.kycraft.lattice.rendering.models.mc.compat.voxy;

import net.minecraft.client.renderer.LevelRenderer;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.Optional;

/** Optional NeoForge Voxy integration, scoped to the current view's renderer. */
public final class VoxyCompat {
    private static final ClassValue<Optional<Method>> SYSTEM = new ClassValue<>() {
        @Override protected Optional<Method> computeValue(Class<?> renderer) {
            for (String name : new String[]{"getVoxyRenderSystem", "voxy$getRenderSystem"}) {
                try {
                    return Optional.of(renderer.getMethod(name));
                } catch (NoSuchMethodException ignored) {
                    // The getter name depends on the port.
                } catch (LinkageError ignored) {
                    break;
                }
            }
            return Optional.empty();
        }
    };

    private VoxyCompat() {}

    /**
     * Checks whether the view should reserve a terrain pass on the render thread.
     * @param renderer current view's level renderer, or null outside a world
     * @return true for a live system or a loaded port with an unknown renderer API
     */
    public static boolean hasTerrainPass(LevelRenderer renderer) {
        return terrainPass(renderer, true);
    }

    /**
     * Checks the current view on the render thread before yielding detail rendering to Voxy.
     * Query again after a renderer reload. The result describes the system, not tile coverage.
     * @param renderer current view's level renderer, or null outside a world
     * @return true only when a supported getter exposes a live render system
     */
    public static boolean hasActiveTerrainPass(LevelRenderer renderer) {
        return terrainPass(renderer, false);
    }

    private static boolean terrainPass(LevelRenderer renderer, boolean unknownPort) {
        ModList mods = ModList.get();
        if (renderer == null || mods == null || !mods.isLoaded("voxy")) return false;
        return probeRenderer(renderer, unknownPort);
    }

    static boolean probeRenderer(Object renderer, boolean unknownPort) {
        Method getter = SYSTEM.get(renderer.getClass()).orElse(null);
        if (getter == null) return unknownPort;
        try {
            return getter.invoke(renderer) != null;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return unknownPort;
        }
    }
}
