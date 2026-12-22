package cn.kycraft.lattice.rendering.canvas.gl;

import cn.kycraft.lattice.rendering.canvas.Canvas2D;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.texture.GpuTexture2D;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Render-thread cache for one fixed-size Canvas2D surface. Owns a reusable CPU raster and a
 * premultiplied RGBA8 texture with mipmaps. Close it on the same GL context after the last draw.
 */
public final class CanvasTexture implements AutoCloseable {
    private final int width, height, pixelRatio;
    private BufferedImage image;
    private GpuTexture2D texture;
    private long revision;
    private boolean painting;
    private boolean closed;

    /**
     * Sets logical dimensions and physical pixels per logical pixel. Allocation is deferred to
     * the first paint. Nonpositive values and sizes exceeding the raster capacity are rejected.
     */
    public CanvasTexture(int width, int height, int pixelRatio) {
        Canvas2D.validateSize(width, height, pixelRatio);
        this.width = width;
        this.height = height;
        this.pixelRatio = pixelRatio;
    }

    /**
     * Returns a borrowed GL name, with the top row at V=0. Paints on first use and whenever the
     * supplied content revision changes. A failed paint can be retried with the same revision.
     * @throws IllegalStateException after close or for recursive access
     * @throws IllegalArgumentException when the requested raster exceeds the GPU texture limit
     */
    public int textureId(long contentRevision, Consumer<Canvas2D> painter) {
        if (closed || painting) throw new IllegalStateException("Closed or recursive canvas texture");
        Objects.requireNonNull(painter);
        if (texture != null && revision == contentRevision) return texture.id();
        painting = true;
        try {
            if (image == null) {
                int maximum = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
                if (width * pixelRatio > maximum || height * pixelRatio > maximum) {
                    throw new IllegalArgumentException("Canvas exceeds GPU texture limits");
                }
                image = Canvas2D.render(width, height, pixelRatio, painter);
            } else {
                Canvas2D.paint(image, width, height, painter);
            }
            int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            if (texture == null) {
                texture = GpuTexture2D.rgba8(image.getWidth(), image.getHeight(), GL12.GL_CLAMP_TO_EDGE, null);
            }
            try {
                texture.uploadArgbMipmapped(pixels, 4);
            } catch (RuntimeException | Error failure) {
                texture.close();
                texture = null;
                throw failure;
            }
            revision = contentRevision;
            return texture.id();
        } finally {
            painting = false;
        }
    }

    /** Releases the raster and GL storage. Calls while the painter is running are rejected. */
    @Override public void close() {
        if (painting) throw new IllegalStateException("Cannot close a painting canvas texture");
        closed = true;
        image = null;
        if (texture != null) texture.close();
    }
}
