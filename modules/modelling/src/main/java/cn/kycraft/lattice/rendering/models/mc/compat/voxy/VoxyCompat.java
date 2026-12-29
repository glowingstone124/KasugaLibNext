package cn.kycraft.lattice.rendering.models.mc.compat.voxy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Optional NeoForge Voxy integration, scoped to the current view's renderer. */
public final class VoxyCompat {
    private static final Set<ResourceKey<Level>> skipTerrain = ConcurrentHashMap.newKeySet();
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

    private static final ClassValue<Optional<Method>> VIEWPORT = new ClassValue<>() {
        @Override protected Optional<Method> computeValue(Class<?> system) {
            try {
                return Optional.of(system.getMethod("getViewport"));
            } catch (NoSuchMethodException | LinkageError ignored) {
                return Optional.empty();
            }
        }
    };

    // A port can render into an intermediate framebuffer. The live viewport, not
    // the GL target id, identifies the view across that blit and renderer reloads.
    static Object viewport(Object renderer) {
        if (renderer == null) return null;
        Method getter = SYSTEM.get(renderer.getClass()).orElse(null);
        if (getter == null) return null;
        try {
            Object system = getter.invoke(renderer);
            if (system == null) return null;
            Method viewport = VIEWPORT.get(system.getClass()).orElse(null);
            return viewport == null ? null : viewport.invoke(system);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private VoxyCompat() {}

    private static final ConcurrentHashMap<ResourceKey<Level>,ResourceKey<Level>> returnLevels = new ConcurrentHashMap<>();

    /**
     * Pairs a terrain-free scene with its usual destination. Supported clients may keep one detached
     * Voxy renderer for that destination and prepare it during single-player world loading. Both
     * dimensions must share the same dimension type. Call on the client before loading a level.
     * On the macOS GLA renderer the geometry cache uses Voxy's 512 MiB minimum by default to
     * bound the memory retained while detached. Explicit Voxy buffer size overrides take priority.
     * This registration includes {@link #excludeTerrain(ResourceKey)} and lasts for the client process.
     *
     * @param scene level that supplies its own scenery
     * @param destination surface to prepare for the return journey
     */
    public static void prepareReturn(ResourceKey<Level> scene, ResourceKey<Level> destination) {
        if (scene.equals(destination)) throw new IllegalArgumentException("A scene and its destination must differ");
        excludeTerrain(scene);
        returnLevels.put(scene, destination);
    }

    static boolean hasReturnScene() {
        return !returnLevels.isEmpty();
    }

    static ResourceKey<Level> returnLevel(ResourceKey<Level> scene) {
        return returnLevels.get(scene);
    }

    /**
     * Registers a terrain-free client dimension before entering it, for example a virtual scene.
     * Supported Voxy ports skip renderer creation and automatic chunk ingestion in that dimension.
     * The registration lasts for the client process, leaves the user's settings intact and can be repeated.
     * @param dimension key of the level whose geometry is supplied by the scene
     */
    public static void excludeTerrain(ResourceKey<Level> dimension) {
        skipTerrain.add(dimension);
    }

    /** Returns whether the current client dimension opted out of Voxy terrain. Call on the render thread. */
    public static boolean terrainExcluded() {
        if (skipTerrain.isEmpty()) return false;
        Minecraft client = Minecraft.getInstance();
        return client != null && client.level != null && terrainExcluded(client.level.dimension());
    }

    /** Checks a chunk's own dimension even when the main camera has already changed levels. */
    public static boolean terrainExcluded(ResourceKey<Level> dimension) {
        return skipTerrain.contains(dimension);
    }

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
