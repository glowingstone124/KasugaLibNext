package cn.kycraft.lattice.rendering.buffer;

import org.jetbrains.annotations.ApiStatus;

/** A render-thread snapshot must not retain the dispatcher or a discarded world. */
@ApiStatus.Internal
public interface TerrainPlacement {
    /** Returns the current placement identity on the render thread. */
    Token lattice$placement();

    /** Identifies one uninterrupted placement of a section in the render grid. */
    final class Token {
        private boolean moved;

        /** Permanently invalidates readers of the old placement on the render thread. */
        public void invalidate() { moved = true; }

        /** Returns whether the section has stayed in its original slot. */
        public boolean current() { return !moved; }
    }
}
