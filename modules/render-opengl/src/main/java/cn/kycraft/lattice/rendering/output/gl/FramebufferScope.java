package cn.kycraft.lattice.rendering.output.gl;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** Preserves distinct read/draw bindings and viewport, including exceptional exits. */
public final class FramebufferScope implements AutoCloseable {
    /**
     * Restores framebuffer and viewport state through the current renderer.
     */
    @FunctionalInterface
    public interface Restorer {
        /**
         * Applies the captured bindings and viewport. Treat the viewport values as read-only;
         * a scope can pass the same array to this callback again.
         *
         * @param readFramebuffer saved read framebuffer binding
         * @param drawFramebuffer saved draw framebuffer binding
         * @param viewport saved viewport x, y, width, and height, in that order
         */
        void restore(int readFramebuffer, int drawFramebuffer, int[] viewport);
    }

    /**
     * Restores the read and draw bindings separately, then restores the viewport using OpenGL.
     */
    public static final Restorer OPENGL = (read, draw, viewport) -> {
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
        GL11.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
    };

    private final int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int[] viewport = new int[4];
    private final Restorer restorer;

    /**
     * Captures the current OpenGL read framebuffer, draw framebuffer and viewport.
     * Closing the scope delegates restoration to the supplied callback.
     *
     * @param restorer callback that applies the captured state
     * @throws NullPointerException if the restorer is null
     */
    public FramebufferScope(Restorer restorer) {
        this.restorer = java.util.Objects.requireNonNull(restorer);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
    }

    /**
     * Invokes the restorer with the bindings and viewport captured at construction.
     * Each call invokes it again.
     */
    @Override
    public void close() { restorer.restore(read, draw, viewport); }
}
