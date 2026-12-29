package cn.kycraft.lattice.rendering.buffer;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TerrainSectionUseTest {
    @Test
    void lateCallbacksCannotPublishIntoTheNextGrid() {
        TerrainSectionUse old = new TerrainSectionUse(new Object());
        TerrainSectionUse next = new TerrainSectionUse(new Object());
        AtomicInteger updates = new AtomicInteger();
        old.updateEntities(updates::incrementAndGet);
        assertEquals(0, old.retire().length);
        old.updateEntities(updates::incrementAndGet);
        next.updateEntities(updates::incrementAndGet);
        assertEquals(2, updates.get());
        assertEquals(0, old.retire().length);
        assertTrue(old.retired());
        assertFalse(next.retired());
    }

    @Test
    void aRendererMayReenterTerrainWhileDrawingItsOwnEntities() {
        Object entities = new Object();
        TerrainSectionUse grid = new TerrainSectionUse(entities);
        synchronized (entities) {
            grid.updateEntities(() -> {
                assertTrue(Thread.holdsLock(entities));
                assertFalse(Thread.holdsLock(grid));
                assertFalse(grid.retired());
            });
            assertEquals(0, grid.retire().length);
        }
        assertTrue(grid.retired());
    }

    @Test
    void retirementDrainsAWriterWithoutLockingOutBufferLookups() throws Exception {
        TerrainSectionUse grid = new TerrainSectionUse(new Object());
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        FutureTask<Void> worker = new FutureTask<>(() -> {
            grid.updateEntities(() -> {
                writing.countDown();
                assertFalse(Thread.holdsLock(grid));
                try {
                    assertTrue(finish.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException ex) {
                    throw new AssertionError(ex);
                }
                assertFalse(grid.retired());
            });
            return null;
        });
        new Thread(worker, "Terrain update").start();
        try {
            assertTrue(writing.await(5, TimeUnit.SECONDS));
            FutureTask<Void> retire = new FutureTask<>(() -> {
                grid.retire();
                return null;
            });
            Thread renderer = new Thread(retire, "Terrain release");
            renderer.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!retire.isDone() && renderer.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline) {
                Thread.yield();
            }
            assertEquals(Thread.State.BLOCKED, renderer.getState());
            assertFalse(grid.retired());
            finish.countDown();
            retire.get(5, TimeUnit.SECONDS);
            worker.get(5, TimeUnit.SECONDS);
            assertTrue(grid.retired());
        } finally {
            finish.countDown();
        }
    }
}
