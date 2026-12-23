package cn.kycraft.lattice.scripting;

/** Component that advances with its owning script runtime. */
public interface Tickable {
    /** Advances the component by one runtime tick. */
    void tick();

    /** Releases runtime resources owned by the component. */
    default void close() {}
}
