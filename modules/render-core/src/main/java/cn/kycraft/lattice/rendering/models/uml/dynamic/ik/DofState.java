package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/** Per-axis authorization; locked axes do not enter the solver variable vector. */
public enum DofState {
    /** The axis participates without explicit interval bounds. */
    FREE,
    /** The axis participates within its configured interval. */
    LIMITED,
    /** The axis is excluded from the solver variables. */
    LOCKED
}
