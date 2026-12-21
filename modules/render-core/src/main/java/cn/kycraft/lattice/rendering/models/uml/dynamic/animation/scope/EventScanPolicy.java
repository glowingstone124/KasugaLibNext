package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/** Controls whether {@link TimeEventScanner} collects occurrences from the supplied interval. */
public enum EventScanPolicy {
    /** Scan an ordinary interval using the playback's source-time boundaries. */
    NORMAL,
    /** Produce no events. A managed animation scope uses this for timeline seeks. */
    SKIP,
    /** Scan a caller-supplied replay interval using the same occurrence rules as {@link #NORMAL}. */
    REPLAY
}
