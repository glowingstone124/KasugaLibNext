package cn.kycraft.lattice.rendering.models.uml.backend;

import java.nio.FloatBuffer;

/** Cache keys include both the geometry and skeleton; only successful work is published. */
public final class SkinningWork {
    /**
     * Large dynamic skeletons pay for a full palette comparison on every changed
     * pose. After this many consecutive misses, pause comparisons for a cooldown
     * of dispatches and rebuild the snapshot from the next successful dispatch.
     */
    static final int LARGE_PALETTE_FLOATS = 1024;
    static final int MAX_REUSE_MISSES = 8;
    static final int REUSE_COOLDOWN_DISPATCHES = 120;

    private boolean sourceReady, resultReady;
    private long uploadedSource, skinnedSource, skinnedSkeleton;
    private int skinnedVertices;

    private boolean snapshotReady;
    private int[] paletteSnapshot;
    private long snapshotSource = Long.MIN_VALUE;
    private long snapshotProgram = Long.MIN_VALUE;
    private long snapshotOutput = Long.MIN_VALUE;
    private int snapshotVertices = -1;
    private int reuseMisses;
    private int reuseCooldown;

    public boolean needsSource(long source) { return !sourceReady || uploadedSource != source; }
    public void sourceUploaded(long source) {
        uploadedSource = source;
        sourceReady = true;
        // A new source payload invalidates any previously published skinning result.
        invalidateResult();
    }
    public boolean needsDispatch(long source, long skeleton, int vertices) {
        return !resultReady || skinnedSource != source || skinnedSkeleton != skeleton || skinnedVertices != vertices;
    }
    public void dispatched(long source, long skeleton, int vertices) {
        skinnedSource = source; skinnedSkeleton = skeleton; skinnedVertices = vertices; resultReady = true;
    }
    public void invalidate() {
        sourceReady = resultReady = false;
        clearSnapshot();
        reuseMisses = 0;
        reuseCooldown = 0;
        paletteSnapshot = null;
    }

    /** Drops the published result while retaining the source upload version. */
    public void invalidateResult() {
        resultReady = false;
        snapshotReady = false;
    }

    /**
     * Whether the last successful dispatch still owns {@code output} for the same
     * program/source/vertex count and was computed from a bit-identical palette.
     * Does not read or alter any GPU state.
     */
    public boolean canReuseSnapshot(long source, long program, long output, int vertices, FloatBuffer palette) {
        if (reuseCooldown > 0) {
            reuseCooldown--;
            return false;
        }
        if (!resultReady || !snapshotReady || !sourceReady || uploadedSource != source
                || skinnedSource != source || skinnedVertices != vertices) return false;
        if (snapshotSource != source || snapshotProgram != program
                || snapshotOutput != output || snapshotVertices != vertices) {
            reuseMisses = 0;
            return false;
        }
        if (palette == null) {
            reuseMisses = 0;
            return false;
        }
        int length = palette.remaining();
        if (length <= 0 || length != paletteSnapshot.length) {
            miss(length);
            return false;
        }
        int base = palette.position();
        for (int i = 0; i < length; i++) {
            if (Float.floatToRawIntBits(palette.get(base + i)) != paletteSnapshot[i]) {
                miss(length);
                return false;
            }
        }
        reuseMisses = 0;
        return true;
    }

    /**
     * Publish the exact palette consumed by a successful transform-feedback draw.
     * Skipped while the large-skeleton cooldown suppresses reuse; the next full
     * dispatch after the cooldown rebuilds the snapshot.
     */
    public void publishSnapshot(long source, long program, long output, int vertices, FloatBuffer palette) {
        if (reuseCooldown > 0 || palette == null) return;
        int length = palette.remaining();
        if (length <= 0) {
            snapshotReady = false;
            return;
        }
        if (paletteSnapshot == null || paletteSnapshot.length != length) paletteSnapshot = new int[length];
        int base = palette.position();
        for (int i = 0; i < length; i++) paletteSnapshot[i] = Float.floatToRawIntBits(palette.get(base + i));
        snapshotSource = source;
        snapshotProgram = program;
        snapshotOutput = output;
        snapshotVertices = vertices;
        snapshotReady = true;
    }

    private void miss(int paletteLength) {
        if (paletteLength < LARGE_PALETTE_FLOATS) return;
        if (++reuseMisses >= MAX_REUSE_MISSES) {
            reuseMisses = 0;
            reuseCooldown = REUSE_COOLDOWN_DISPATCHES;
            snapshotReady = false;
        }
    }

    private void clearSnapshot() {
        snapshotReady = false;
        snapshotSource = snapshotProgram = snapshotOutput = Long.MIN_VALUE;
        snapshotVertices = -1;
    }
}
