package cn.kycraft.lattice.rendering.buffer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TerrainJobTest {
    @AfterEach
    void clear() {
        TerrainJob.Scope.set(null);
    }

    @Test
    void unrelatedUploadsUseVanillaRunnable() {
        Runnable upload = () -> {};
        assertSame(upload, TerrainJob.Scope.guard(upload, () -> fail("unexpected discard")));
    }

    @Test
    void lateUploadBelongsToTheSubmittingJobEvenAfterTheSlotReturns() throws Exception {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger uploaded = new AtomicInteger();
        AtomicInteger released = new AtomicInteger();
        FutureTask<Runnable> worker = new FutureTask<>(() -> {
            TerrainJob.Scope.set(cancelled::get);
            try {
                return TerrainJob.Scope.guard(uploaded::incrementAndGet, released::incrementAndGet);
            } finally {
                TerrainJob.Scope.set(null);
            }
        });
        new Thread(worker, "Compile first placement").start();
        Runnable late = worker.get(5, TimeUnit.SECONDS);
        cancelled.set(true);
        TerrainJob.Scope.set(() -> false);
        Runnable current = TerrainJob.Scope.guard(uploaded::incrementAndGet, released::incrementAndGet);
        current.run();
        late.run();
        assertEquals(1, uploaded.get());
        assertEquals(1, released.get());
    }

    @Test
    void uploadSubmittedByActiveJobSurvivesACancelledOuterJob() {
        TerrainJob outer = () -> true;
        TerrainJob.Scope.set(outer);
        TerrainJob saved = TerrainJob.Scope.current();
        TerrainJob.Scope.set(() -> false);
        AtomicBoolean uploaded = new AtomicBoolean();
        Runnable task = TerrainJob.Scope.guard(() -> uploaded.set(true), () -> fail("unexpected discard"));
        TerrainJob.Scope.set(saved);
        assertSame(outer, TerrainJob.Scope.current());
        task.run();
        assertTrue(uploaded.get());
    }

    @Test
    void retainedPlacementIsInvalidAfterAFullWrap() {
        TerrainPlacement.Token first = new TerrainPlacement.Token();
        assertTrue(first.current());
        first.invalidate();
        TerrainPlacement.Token returned = new TerrainPlacement.Token();
        assertFalse(first.current());
        assertTrue(returned.current());
    }
}
