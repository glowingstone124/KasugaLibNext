package cn.kycraft.lattice.scripting.discovery;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.resource.ScriptSubmissionRing;
import org.slf4j.Logger;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Owns a package engine during asynchronous execution. The worker runs queued calls,
 * drains bounded submission rings, delivers pending ticks and closes the engine on exit.
 * Engine construction and initialization take place before it is handed to this thread.
 */
public class ScriptThread extends Thread {
    private static final Logger LOGGER = LogUtils.getLogger();

    private final ScriptThreadGroup group;
    private final ScriptEngine engine;
    private final Queue<Runnable> pendingTasks = new ArrayDeque<>();
    private final CopyOnWriteArrayList<ScriptSubmissionRing> submissionRings = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Runnable> terminationActions = new CopyOnWriteArrayList<>();
    private final AtomicBoolean shouldShutdown = new AtomicBoolean(false);
    private volatile boolean tickReady = true;
    private final CompletableFuture<Void> shutdownFuture = new CompletableFuture<>();

    ScriptThread(ScriptThreadGroup group, ScriptEngine engine, String entryName) {
        super(group.getThreadGroup(), "Script-" + group.getPackageName() + "-" + entryName);
        this.group = group;
        this.engine = engine;
    }

    /**
     * Drains queued work on the engine's owner thread. Each iteration polls one ordinary task, gives each submission ring a bounded turn, then consumes a pending tick. On exit it closes rings, runs registered termination actions, and closes the engine.
     */
    @Override
    public void run() {
        try {
            while (!shouldShutdown.get()) {
                try {
                    Runnable task;
                    synchronized (pendingTasks) {
                        task = pendingTasks.poll();
                    }
                    if (task != null) task.run();
                    for (ScriptSubmissionRing ring : submissionRings) ring.drain(64, 2_000_000);
                    boolean tick;
                    synchronized (this) { tick = tickReady; tickReady = false; }
                    if (tick) engine.tick();

                    synchronized (this) {
                        while (!tickReady && !hasWork() && !shouldShutdown.get()) {
                            this.wait();
                        }
                    }
                } catch (InterruptedException e) {
                    if (shouldShutdown.get()) break;
                } catch (RuntimeException e) {
                    LOGGER.error("Error in script thread {}", getName(), e);
                }
            }
        } finally {
            submissionRings.forEach(ScriptSubmissionRing::close);
            try {
                for (Runnable action : terminationActions) {
                    try { action.run(); } catch (RuntimeException error) { LOGGER.error("Script cleanup failed", error); }
                }
                engine.close();
            } finally {
                group.onThreadTerminated(this);
                shutdownFuture.complete(null);
            }
        }
    }

    void dispatchTick() {
        synchronized (this) {
            tickReady = true;
            this.notify();
        }
    }

    /**
     * Queues a task on this script thread.
     *
     * @param task the task to run on the script thread
     * @throws java.util.concurrent.RejectedExecutionException if the thread is shutting down or
     *         its bounded queue is full
     */
    public void recordCall(Runnable task) {
        synchronized (pendingTasks) {
            if (shouldShutdown.get()) throw new java.util.concurrent.RejectedExecutionException("Script thread closed");
            if (pendingTasks.size() >= 4096) throw new java.util.concurrent.RejectedExecutionException("Script task queue full");
            pendingTasks.add(task);
        }
        wakeup();
    }

    private boolean hasWork() {
        synchronized (pendingTasks) { if (!pendingTasks.isEmpty()) return true; }
        return submissionRings.stream().anyMatch(ScriptSubmissionRing::hasPending);
    }

    /** Wakes the script thread so it can process pending work. */
    public void wakeup() { synchronized (this) { this.notifyAll(); } }

    /**
     * Creates a bounded submission ring drained by this thread on every loop iteration.
     *
     * @param scopeId the resource scope associated with the ring
     * @param generation the scope generation associated with the ring
     * @param capacity the maximum number of queued submissions
     * @return the new submission ring
     */
    public ScriptSubmissionRing createSubmissionRing(String scopeId, long generation, int capacity) {
        synchronized (pendingTasks) {
            if (shouldShutdown.get()) throw new java.util.concurrent.RejectedExecutionException("Script thread closed");
            ScriptSubmissionRing ring = new ScriptSubmissionRing(scopeId, generation, this, capacity, this::wakeup);
            submissionRings.add(ring); return ring;
        }
    }

    /**
     * Registers a resource cleanup action for this thread.
     *
     * @param action the cleanup action
     */
    public void onTermination(Runnable action) {
        synchronized (pendingTasks) {
            if (shouldShutdown.get()) throw new java.util.concurrent.RejectedExecutionException("Script thread closed");
            terminationActions.add(action);
        }
    }

    /**
     * Returns whether {@code candidate} is the engine owned by this thread.
     *
     * @param candidate the engine to compare
     * @return whether this thread owns the engine
     */
    public boolean owns(ScriptEngine candidate) { return engine == candidate; }

    /**
     * Requests shutdown and returns a future completed after cleanup and engine close.
     *
     * @return the shutdown completion future
     */
    public CompletableFuture<Void> shutdown() {
        synchronized (pendingTasks) { shouldShutdown.set(true); pendingTasks.clear(); }
        submissionRings.forEach(ScriptSubmissionRing::close);
        this.interrupt();
        return shutdownFuture;
    }
}
