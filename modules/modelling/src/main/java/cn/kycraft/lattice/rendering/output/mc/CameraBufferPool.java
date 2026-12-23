package cn.kycraft.lattice.rendering.output.mc;
/** Native pool close retires borrowed packs only after their asynchronous job returns them. */
public interface CameraBufferPool {
    /** Marks the native pool as owned by an asynchronous camera job. */
    void lattice$own();
    /** Releases the native pool after the asynchronous job returns it. */
    void lattice$close();
}
