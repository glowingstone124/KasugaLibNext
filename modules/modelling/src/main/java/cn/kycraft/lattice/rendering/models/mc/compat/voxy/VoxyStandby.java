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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Render-thread ownership transfer between a surface renderer and its terrain-free scene. */
@ApiStatus.Internal
public final class VoxyStandby {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static Entry saved;

    // Port callbacks can synchronously reload resources. While busy the caller owns the
    // candidate locally, so a nested clear invalidates it without closing it mid-call.
    private enum Phase { IDLE, BUSY, CANCELLED }
    private static Phase phase = Phase.IDLE;

    record Entry(ResourceKey<Level> surface, Object engine, Object services, Object renderer,
                 Settings settings, Method shutdown) {}
    record Settings(float distance, float subdivision, boolean fog, Object occlusion) {}

    @FunctionalInterface
    interface Lookup<T> {
        T get() throws ReflectiveOperationException;
    }

    @FunctionalInterface
    interface Warmup {
        void run(Object renderer) throws ReflectiveOperationException;
    }

    private VoxyStandby() {}

    /**
     * On the render thread, drop incompatible state and prepare a detached surface during initial
     * loading. Failed or invalidated preparations leave normal renderer creation available.
     * @param old previous client level, or null during initial loading or resource reload
     * @param next incoming client level, or null on disconnect
     */
    public static void enter(ClientLevel old, ClientLevel next) {
        if (cancelPending()) return;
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
        prepare(() -> create(surface, ground), renderer -> {
            if (isMetalBridge()) prime(renderer, ground);
        });
    }

    private static Entry create(ResourceKey<Level> surface, ServerLevel ground) throws ReflectiveOperationException {
        Settings settings = settings();
        if (settings == null || phase == Phase.CANCELLED) return null;
        Object services = services();
        if (services == null || phase == Phase.CANCELLED) return null;
        Class<?> system = api("client.core.VoxyRenderSystem");
        Method shutdown = system.getMethod("shutdown");
        Constructor<?> create = system.getConstructor(api("common.world.WorldEngine"), api("common.thread.ServiceManager"));
        Object engine = api("commonImpl.WorldIdentifier").getMethod("ofEngine", Level.class).invoke(null, ground);
        if (engine == null || phase == Phase.CANCELLED) return null;
        Object renderer = create.newInstance(engine, services);
        return new Entry(surface, engine, services, renderer, settings, shutdown);
    }

    static void prepare(Lookup<Entry> create, Warmup warmup) {
        if (phase != Phase.IDLE || saved != null) return;
        phase = Phase.BUSY;
        Entry candidate = null;
        try {
            candidate = create.get();
            if (candidate == null || phase == Phase.CANCELLED) return;
            warmup.run(candidate.renderer);
            if (phase == Phase.CANCELLED) return;
            LOGGER.info("Prepared detached Voxy surface for {}", candidate.surface.location());
            saved = candidate;
            candidate = null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            LOGGER.warn("Voxy surface preparation unavailable, deferring to normal creation", recoverable(exception));
        } finally {
            finish(candidate);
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
                    if (viewport == null || phase == Phase.CANCELLED) return;
                    render.invoke(renderer, viewport);
                    if (phase == Phase.CANCELLED) return;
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

    /**
     * Offer the primary renderer to its paired scene on the render thread.
     * @param old outgoing surface level
     * @param next incoming scene level
     * @param renderer live Voxy renderer
     * @return true if standby took ownership, false if the caller should close the renderer
     */
    public static boolean suspend(ClientLevel old, ClientLevel next, Object renderer) {
        if (phase != Phase.IDLE || old == null || next == null || old.dimension() != VoxyCompat.returnLevel(next.dimension())
                || saved != null || !eligible()) return false;
        phase = Phase.BUSY;
        try {
            Settings settings = settings();
            if (settings == null || phase == Phase.CANCELLED) return false;
            Object services = services();
            if (services == null || phase == Phase.CANCELLED) return false;
            Class<?> type = renderer.getClass();
            Object engine = type.getMethod("getEngine").invoke(renderer);
            if (phase == Phase.CANCELLED) return false;
            Field bounds = type.getField("chunkBoundRenderer");
            Object chunks = bounds.get(renderer);
            chunks.getClass().getMethod("reset").invoke(chunks);
            Method shutdown = type.getMethod("shutdown");
            if (phase == Phase.CANCELLED) return false;
            LOGGER.info("Suspended Voxy surface for {}", old.dimension().location());
            saved = new Entry(old.dimension(), engine, services, renderer, settings, shutdown);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            LOGGER.debug("Voxy renderer will close normally", recoverable(exception));
            return false;
        } finally {
            phase = Phase.IDLE;
        }
    }

    /**
     * Claim a compatible renderer on the render thread. A failed check retires the candidate.
     * @param engine current Voxy world engine, compared by identity
     * @param services current Voxy service manager, compared by identity
     * @return the renderer, transferring ownership to the caller, or null to use normal creation
     */
    public static Object take(Object engine, Object services) {
        return take(engine, services, VoxyStandby::settings);
    }

    static Object take(Object engine, Object services, Lookup<Settings> current) {
        if (phase != Phase.IDLE || saved == null) return null;
        Entry entry = saved;
        saved = null;
        phase = Phase.BUSY;
        try {
            if (entry.engine != engine || entry.services != services || !entry.settings.equals(current.get())
                    || phase == Phase.CANCELLED) return null;
            LOGGER.info("Resumed Voxy surface for {}", entry.surface.location());
            Object renderer = entry.renderer;
            entry = null;
            return renderer;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            LOGGER.debug("Could not compare Voxy render settings", recoverable(exception));
            return null;
        } finally {
            finish(entry);
        }
    }

    /**
     * Retire the detached renderer before resource reload or client shutdown on the render thread.
     * Reentrant calls cancel a pending transfer. Recoverable shutdown failures are logged once.
     * VM failures and thread termination propagate after detachment.
     */
    public static void clear() {
        if (cancelPending() || saved == null) return;
        Entry entry = saved;
        saved = null;
        phase = Phase.BUSY;
        finish(entry);
    }

    private static boolean cancelPending() {
        if (phase == Phase.IDLE) return false;
        phase = Phase.CANCELLED;
        return true;
    }

    private static void finish(Entry entry) {
        try {
            if (entry != null) entry.shutdown.invoke(entry.renderer);
        } catch (ReflectiveOperationException | RuntimeException | Error exception) {
            LOGGER.warn("Failed to release the detached Voxy renderer for {}", entry.surface, recoverable(exception));
        } finally {
            phase = Phase.IDLE;
        }
    }

    @SuppressWarnings("removal")
    private static Throwable recoverable(Throwable failure) {
        while (failure instanceof InvocationTargetException invocation && invocation.getCause() != null) {
            failure = invocation.getCause();
        }
        if (failure instanceof VirtualMachineError fatal) throw fatal;
        if (failure instanceof ThreadDeath death) throw death;
        if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
        return failure;
    }
}
