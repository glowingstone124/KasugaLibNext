package cn.kycraft.lattice.rendering.buffer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** The rebuild or transparency sort which owns a pending upload. */
@ApiStatus.Internal
public interface TerrainJob {
    /** True once this worker can no longer publish its buffered changes. */
    boolean lattice$cancelled();

    // Compilation and submission happen together on one worker, but the
    // upload's runnable executes later on the render thread. Carry only the
    // submitting job across that boundary. Nested synchronous builds are legal.
    /** Tracks the worker submitting each GL upload, including nested synchronous rebuilds. */
    final class Scope {
        private static final ThreadLocal<TerrainJob> CURRENT = new ThreadLocal<>();

        private Scope() {}

        /** Returns the current thread's submitting job, or null outside a build. */
        public static @Nullable TerrainJob current() {
            return CURRENT.get();
        }

        /**
         * Installs the current worker's job. Restore the previous value in a finally block, passing
         * null to leave the outermost build.
         */
        public static void set(@Nullable TerrainJob job) {
            if (job == null) CURRENT.remove();
            else CURRENT.set(job);
        }

        /**
         * Captures the current job for the render thread. The returned task runs the upload unless the
         * owner was cancelled, in which case it releases the payload via discard. An unowned upload
         * runs directly.
         */
        public static Runnable guard(Runnable upload, Runnable discard) {
            TerrainJob owner = current();
            if (owner == null) return upload;
            return () -> {
                if (owner.lattice$cancelled()) discard.run();
                else upload.run();
            };
        }
    }
}
