package cn.kycraft.lattice.scripting.discovery;

import jakarta.annotation.Nullable;
import cn.kycraft.lattice.scripting.ScriptEngine;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Owns script threads and nested script thread groups for one package scope. */
public class ScriptThreadGroup {
    private final String packageName;
    private final ThreadGroup threadGroup;
    private final Map<String, ScriptThread> threads = new java.util.concurrent.ConcurrentHashMap<>();
    private final Set<ScriptThreadGroup> children = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private boolean closed;
    private final CompletableFuture<Void> termination = new CompletableFuture<>();
    @Nullable
    private final ScriptThreadGroup parent;

    /**
     * Creates a script thread group.
     *
     * @param packageName the package name used for thread names and grouping
     * @param parent the parent group, or {@code null} for a root group
     */
    public ScriptThreadGroup(String packageName, @Nullable ScriptThreadGroup parent) {
        this.packageName = packageName;
        this.parent = parent;
        this.threadGroup = parent != null
            ? new ThreadGroup(parent.threadGroup, packageName)
            : new ThreadGroup(packageName);
    }

    /**
     * Creates and starts a script thread.
     *
     * @param entryName the entry-point name used in the thread name
     * @param engine the engine owned by the new thread
     * @return the started script thread
     */
    public synchronized ScriptThread createThread(String entryName, ScriptEngine engine) {
        if (closed || threads.containsKey(entryName)) throw new IllegalStateException("Closed group or duplicate script thread");
        ScriptThread thread = new ScriptThread(this, engine, entryName);
        threads.put(entryName, thread);
        thread.start();
        return thread;
    }

    /** Dispatches a tick notification to this group and all descendants. */
    public void dispatchTick() {
        for (ScriptThread thread : threads.values()) {
            thread.dispatchTick();
        }
        for (ScriptThreadGroup child : children) {
            child.dispatchTick();
        }
    }

    /**
     * Creates a nested script thread group.
     *
     * @param childPackageName the child package name
     * @return the new child group
     */
    public synchronized ScriptThreadGroup createChild(String childPackageName) {
        if (closed) throw new IllegalStateException("Script thread group closed");
        ScriptThreadGroup child = new ScriptThreadGroup(childPackageName, this);
        children.add(child);
        return child;
    }

    /**
     * Shuts down this group, its threads and all descendant groups.
     *
     * @return a future completed after all owned resources have stopped
     */
    public CompletableFuture<Void> shutdown() {
        List<ScriptThread> ownThreads;
        List<ScriptThreadGroup> ownChildren;
        synchronized (this) {
            if (closed) return termination;
            closed = true; ownThreads = List.copyOf(threads.values()); ownChildren = List.copyOf(children);
            threads.clear(); children.clear();
        }
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (ScriptThread thread : ownThreads) {
            futures.add(thread.shutdown());
        }
        for (ScriptThreadGroup child : ownChildren) {
            futures.add(child.shutdown());
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).whenComplete((ignored, failure) -> {
            if (failure == null) termination.complete(null); else termination.completeExceptionally(failure);
        });
        return termination;
    }

    void onThreadTerminated(ScriptThread thread) {
        threads.values().removeIf(candidate -> candidate == thread);
    }

    /**
     * Returns the package name associated with this group.
     *
     * @return the package name
     */
    public String getPackageName() { return packageName; }

    /**
     * Returns the Java thread group used by this group.
     *
     * @return the Java thread group
     */
    public ThreadGroup getThreadGroup() { return threadGroup; }
}
