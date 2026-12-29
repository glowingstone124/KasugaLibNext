package cn.kycraft.lattice.rendering.models.mc.compat.voxy;

import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.ApiStatus;
import org.slf4j.Logger;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Render-thread ownership transfer between a surface renderer and its terrain-free scene. */
@ApiStatus.Internal
public final class VoxyStandby {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static Entry saved;

    private record Entry(ResourceKey<Level> surface, Object engine, Object services, Object renderer,
                         Settings settings, Method shutdown) {}
    private record Settings(float distance, float subdivision, boolean fog, Object occlusion) {}

    private VoxyStandby() {}

    /** Drops incompatible state and prepares the expected surface once, under the initial loading screen. */
    public static void enter(ClientLevel old, ClientLevel next) {
        // Roxy may detach the current renderer before LevelRenderer.setLevel reaches
        // this callback. The scene itself and the return level both own that pair.
        if (saved != null && (next == null || next.dimension() != saved.surface
                && VoxyCompat.returnLevel(next.dimension()) != saved.surface)) clear();
        if (old != null || next == null || saved != null) return;
        ResourceKey<Level> surface = VoxyCompat.returnLevel(next.dimension());
        if (surface == null || !eligible()) return;
        Minecraft client = Minecraft.getInstance();
        if (client.getSingleplayerServer() == null) return;
        ServerLevel ground = client.getSingleplayerServer().getLevel(surface);
        if (ground == null || !ground.dimensionTypeRegistration().unwrapKey()
                .equals(next.dimensionTypeRegistration().unwrapKey())) return;
        try {
            Settings settings = settings();
            if (settings == null) return;
            Object services = services();
            if (services == null) return;
            Class<?> system = api("client.core.VoxyRenderSystem");
            Method shutdown = system.getMethod("shutdown");
            Constructor<?> create = system.getConstructor(api("common.world.WorldEngine"), api("common.thread.ServiceManager"));
            Object engine = api("commonImpl.WorldIdentifier").getMethod("ofEngine", Level.class).invoke(null, ground);
            if (engine == null) return;
            Object renderer = create.newInstance(engine, services);
            saved = new Entry(surface, engine, services, renderer, settings, shutdown);
            LOGGER.info("Prepared detached Voxy surface for {}", surface.location());
            if (isMetalBridge()) prime(renderer, ground);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            clear();
            LOGGER.warn("Voxy surface preparation unavailable, deferring to normal creation", exception);
        }
    }

    // The Metal translation path compiles the compute and draw pipelines at first dispatch.
    // Exercise them on an isolated target while the loading screen still owns the frame.
    private static void prime(Object renderer, ServerLevel ground) throws ReflectiveOperationException {
        Class<?> fog = Class.forName("net.rasanovum.roxy.fog.RoxyFogParameters");
        Class<?> system = renderer.getClass();
        Method setup = system.getMethod("setupViewport", Matrix4fc.class, Matrix4fc.class, fog,
                double.class, double.class, double.class);
        Method render = system.getMethod("renderOpaque", api("client.core.rendering.Viewport"));
        Object air = fog.getMethod("current").invoke(null);
        double x = ground.getSharedSpawnPos().getX() + .5;
        double z = ground.getSharedSpawnPos().getZ() + .5;
        try (GuiRenderScope ignored = new GuiRenderScope()) {
            TextureTarget target = new TextureTarget(128, 128, true, Minecraft.ON_OSX);
            try {
                Matrix4f projection = new Matrix4f().perspective(1.2f, 1, .05f, 1024);
                Matrix4f view = new Matrix4f().rotationX(.7f);
                for (int i = 0; i < 3; i++) {
                    target.clear(Minecraft.ON_OSX);
                    target.bindWrite(true);
                    Object viewport = setup.invoke(renderer, projection, view, air, x, 144.0, z);
                    if (viewport == null) return;
                    render.invoke(renderer, viewport);
                }
                LOGGER.info("Prepared Voxy surface pipelines for {}", ground.dimension().location());
            } finally {
                target.destroyBuffers();
            }
        }
    }

    /**
     * Limit an automatically sized, persistently retained geometry buffer on GLA. Its reported
     * free memory includes shared RAM, so a default 4 GiB buffer can stall the first Metal uploads.
     *
     * @param requested byte size calculated by the installed Voxy client
     * @return byte size to allocate, unchanged for manual overrides or unrelated clients
     */
    public static long geometryBudget(long requested) {
        if (!VoxyCompat.hasReturnScene() || !eligible() || !isMetalBridge()) return requested;
        return boundedBytes(requested, System.getProperty("voxy.geometryBufferSizeOverrideMB", ""));
    }

    static long boundedBytes(long requested, String override) {
        return override.isEmpty() ? Math.min(requested, 512L << 20) : requested;
    }

    private static boolean isMetalBridge() {
        if (!Minecraft.ON_OSX) return false;
        String version = GL11.glGetString(GL11.GL_VERSION);
        return version != null && version.contains("(gla ");
    }

    private static boolean eligible() {
        return RenderSystem.isOnRenderThread() && ModList.get().isLoaded("roxy") && !ModList.get().isLoaded("iris")
                && !Boolean.getBoolean("lattice.voxy.disableStandby");
    }

    private static Class<?> api(String name) throws ClassNotFoundException {
        return Class.forName("me.cortex.voxy." + name);
    }

    private static Object services() throws ReflectiveOperationException {
        Object instance = api("commonImpl.VoxyCommon").getMethod("getInstance").invoke(null);
        return instance == null ? null : instance.getClass().getMethod("getServiceManager").invoke(instance);
    }

    private static Settings settings() throws ReflectiveOperationException {
        Class<?> type = api("client.config.VoxyConfig");
        Object value = type.getField("CONFIG").get(null);
        if (value == null || !type.getField("enabled").getBoolean(value)
                || !type.getField("enableRendering").getBoolean(value)) return null;
        return new Settings(type.getField("sectionRenderDistance").getFloat(value),
                type.getField("subDivisionSize").getFloat(value),type.getField("useEnvironmentalFog").getBoolean(value),
                type.getMethod("getSSAOMode").invoke(value));
    }

    /** Transfers ownership from the primary renderer when entering its paired scene. */
    public static boolean suspend(ClientLevel old, ClientLevel next, Object renderer) {
        if (old == null || next == null || old.dimension() != VoxyCompat.returnLevel(next.dimension())
                || saved != null || !eligible()) return false;
        try {
            Settings settings = settings();
            Object services = services();
            if (settings == null || services == null) return false;
            Class<?> type = renderer.getClass();
            Object engine = type.getMethod("getEngine").invoke(renderer);
            Field bounds = type.getField("chunkBoundRenderer");
            Object chunks = bounds.get(renderer);
            chunks.getClass().getMethod("reset").invoke(chunks);
            saved = new Entry(old.dimension(), engine, services, renderer, settings, type.getMethod("shutdown"));
            LOGGER.info("Suspended Voxy surface for {}", old.dimension().location());
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            LOGGER.debug("Voxy renderer will close normally", exception);
            return false;
        }
    }

    /** Returns the matching cached renderer exactly once, otherwise releases it and returns null. */
    public static Object take(Object engine, Object services) {
        if (saved == null) return null;
        Entry entry = saved;
        try {
            if (entry.engine == engine && entry.services == services && entry.settings.equals(settings())) {
                saved = null;
                LOGGER.info("Resumed Voxy surface for {}", entry.surface.location());
                return entry.renderer;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            LOGGER.debug("Could not compare Voxy render settings", exception);
        }
        clear();
        return null;
    }

    /** Releases the detached system before the associated client instance or resources are destroyed. */
    public static void clear() {
        if (saved == null) return;
        Entry entry = saved;
        saved = null;
        try {
            entry.shutdown.invoke(entry.renderer);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to release the detached Voxy renderer", exception);
        }
    }
}
