package cn.kycraft.lattice.rendering.models.mc.compat.voxy;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyStandby.Entry;
import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyStandby.Settings;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

@Execution(ExecutionMode.SAME_THREAD)
class VoxyStandbyTest {
    private static final ResourceKey<Level> SURFACE =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("test:surface"));
    private final Object engine = new Object();
    private final Object services = new Object();
    private final Settings settings = new Settings(64, 2, true, "ambient");
    private final Renderer renderer = new Renderer();

    static class Renderer {
        int calls;
        Runnable onShutdown = () -> {};

        public void shutdown() {
            calls++;
            onShutdown.run();
        }

        private void inaccessible() {}
    }

    // Initialization of a static method's owner fails directly in Method.invoke.
    static class MissingDependency {
        static final Object PORT = loadPort();

        private static Object loadPort() {
            throw new NoClassDefFoundError("missing Voxy dependency");
        }

        public static void shutdown() {}
    }

    // An Error from the declaring class initializer escapes Method.invoke unwrapped.
    static class FailingInitializer {
        static {
            failInitialization();
        }

        private static void failInitialization() {
            throw new AssertionError("renderer initialization failed during cleanup");
        }

        public static void shutdown() {}
    }

    private Entry entry() throws ReflectiveOperationException {
        return new Entry(SURFACE, engine, services, renderer, settings, Renderer.class.getMethod("shutdown"));
    }

    private void save() {
        VoxyStandby.prepare(this::entry, ignored -> {});
    }

    private Object take() {
        return VoxyStandby.take(engine, services, () -> settings);
    }

    @AfterEach
    void clear() {
        VoxyStandby.clear();
    }

    @Test
    void detachesBeforeReentrantShutdownAndCanPrepareAgain() {
        Object[] claimed = {renderer};
        renderer.onShutdown = () -> {
            claimed[0] = take();
            VoxyStandby.clear();
            throw new IllegalStateException("already shutting down");
        };
        save();
        VoxyStandby.clear();
        VoxyStandby.clear();
        assertNull(claimed[0]);
        assertNull(take());
        assertEquals(1, renderer.calls);
        save();
        assertSame(renderer, take());
        assertNull(take());
        VoxyStandby.clear();
        assertEquals(1, renderer.calls);
    }

    @Test
    void reloadAndDisconnectTolerateDirectReflectionFailures() throws Exception {
        for (Method shutdown : new Method[]{Renderer.class.getDeclaredMethod("inaccessible"),
                Object.class.getMethod("equals", Object.class), MissingDependency.class.getMethod("shutdown")}) {
            VoxyStandby.prepare(() -> new Entry(SURFACE, engine, services, renderer, settings, shutdown), ignored -> {});
            VoxyStandby.enter(null, null);
            assertNull(take());
        }
        save();
        assertSame(renderer, take());
    }

    @Test
    void directShutdownErrorCannotBreakReloadOrLeaveAStaleRenderer() throws Exception {
        Method shutdown = FailingInitializer.class.getMethod("shutdown");
        VoxyStandby.prepare(() -> new Entry(SURFACE, engine, services, renderer, settings, shutdown), ignored -> {});
        assertDoesNotThrow(VoxyStandby::clear);
        assertNull(take());
        save();
        assertSame(renderer, take());
    }

    @Test
    void failedWarmupRetiresOnlyItsOwnCandidateEvenWhenShutdownFails() {
        renderer.onShutdown = () -> { throw new NoSuchMethodError("obsolete port"); };
        VoxyStandby.prepare(this::entry, ignored -> { throw new NoSuchMethodException("renderOpaque"); });
        assertNull(take());
        assertEquals(1, renderer.calls);
        VoxyStandby.prepare(() -> { throw new NoClassDefFoundError("world engine"); }, ignored -> {});
        assertNull(take());
        assertEquals(1, renderer.calls);
    }

    @Test
    void clearDuringWarmupDefersShutdownAndCancelsPublication() {
        int[] during = {-1};
        VoxyStandby.prepare(this::entry, ignored -> {
            assertNull(take());
            save();
            VoxyStandby.clear();
            during[0] = renderer.calls;
        });
        assertEquals(0, during[0]);
        assertEquals(1, renderer.calls);
        assertNull(take());
    }

    @Test
    void disconnectDuringConstructionSkipsWarmupAndDisposesTheLateResult() {
        VoxyStandby.prepare(() -> {
            VoxyStandby.enter(null, null);
            return entry();
        }, ignored -> fail("disconnected renderer was warmed up"));
        assertNull(take());
        assertEquals(1, renderer.calls);
    }

    @Test
    void failedTakeFallsBackEvenIfShutdownAlsoFails() {
        renderer.onShutdown = () -> { throw new IllegalStateException("partial teardown"); };
        save();
        assertNull(VoxyStandby.take(new Object(), services));
        save();
        assertNull(VoxyStandby.take(engine, new Object()));
        save();
        assertNull(VoxyStandby.take(engine, services, () -> null));
        save();
        assertNull(VoxyStandby.take(engine, services, () -> new Settings(128, 2, true, "ambient")));
        save();
        assertNull(VoxyStandby.take(engine, services, () -> { throw new NoClassDefFoundError("settings"); }));
        assertNull(take());
        assertEquals(5, renderer.calls);
    }

    @Test
    void reloadWhileComparingSettingsCannotHandOutTheClosedRenderer() {
        save();
        assertNull(VoxyStandby.take(engine, services, () -> {
            assertNull(take());
            VoxyStandby.clear();
            return settings;
        }));
        assertEquals(1, renderer.calls);
        assertNull(take());
    }

    @Test
    void reflectiveVmFailureEscapesUnchangedAfterDetachment() {
        InternalError fatal = new InternalError("simulated VM failure");
        renderer.onShutdown = () -> { throw fatal; };
        save();
        assertSame(fatal, assertThrows(InternalError.class, VoxyStandby::clear));
        assertNull(take());
        VoxyStandby.clear();
        assertEquals(1, renderer.calls);
        renderer.onShutdown = () -> {};
        save();
        assertSame(fatal, assertThrows(InternalError.class, () -> VoxyStandby.take(engine, services,
                () -> { throw new InvocationTargetException(fatal); })));
        assertEquals(2, renderer.calls);
        save();
        assertSame(renderer, take());
    }

    @Test
    @SuppressWarnings("removal")
    void wrappedThreadDeathEscapesEvenWhenCleanupAlsoFails() {
        ThreadDeath death = new ThreadDeath();
        renderer.onShutdown = () -> { throw new NoSuchMethodError("broken shutdown"); };
        assertSame(death, assertThrows(ThreadDeath.class, () ->
                VoxyStandby.prepare(this::entry, ignored -> {
                    throw new InvocationTargetException(new InvocationTargetException(death));
                })));
        assertEquals(1, renderer.calls);
        assertNull(take());
    }

    @Test
    void reflectiveInterruptionRestoresTheThreadFlag() {
        save();
        try {
            assertNull(VoxyStandby.take(engine, services, () -> {
                throw new InvocationTargetException(new InterruptedException("reload interrupted"));
            }));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(1, renderer.calls);
        } finally {
            Thread.interrupted();
        }
    }
}
