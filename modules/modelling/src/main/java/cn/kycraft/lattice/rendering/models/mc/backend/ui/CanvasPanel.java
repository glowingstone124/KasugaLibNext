package cn.kycraft.lattice.rendering.models.mc.backend.ui;

import cn.kycraft.lattice.rendering.canvas.Canvas2D;
import cn.kycraft.lattice.rendering.canvas.gl.CanvasTexture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.navigation.ScreenRectangle;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Cached Canvas2D panel for a Screen or {@link UIBackend}. Use on the client render thread.
 * Layout and input use logical pixels. UIBackend registers GuiEventListener subclasses for input.
 * For interactive Screen panels, also implement NarratableEntry and use addRenderableWidget.
 * Use addRenderableOnly for display-only panels. Subtract the layout origin from pointer coordinates.
 * World registrations own their caches. Call {@link #close()} when removing a panel from a Screen.
 */
public class CanvasPanel implements Renderable, LayoutElement, AutoCloseable {
    private final int width, height, pixelRatio;
    private final Consumer<Canvas2D> painter;
    private int x, y;
    // Render-thread sequence. A snapshot and its source can invalidate independently.
    private static long nextRevision;
    private long revision;
    private WorldUiCanvas screenCanvas;

    /**
     * Creates a panel at (0, 0). The painter draws from the panel's local top left, on first use
     * and after invalidation. Width, height and the integer pixel ratio must be positive.
     */
    public CanvasPanel(int width, int height, int pixelRatio, Consumer<Canvas2D> painter) {
        Canvas2D.validateSize(width, height, pixelRatio);
        this.width = width;
        this.height = height;
        this.pixelRatio = pixelRatio;
        this.painter = Objects.requireNonNull(painter);
    }

    /** Requests a repaint at the next draw. Multiple changes before a draw are coalesced. */
    public void invalidate() { revision = ++nextRevision; }

    /** Physical pixels per logical pixel, independent of Minecraft's GUI scale. */
    public int pixelRatio() { return pixelRatio; }

    CanvasPanel displayCopy(Consumer<Canvas2D> fallback) {
        CanvasPanel copy = new CanvasPanel(width, height, pixelRatio, fallback);
        copy.x = x;
        copy.y = y;
        copy.revision = revision;
        return copy;
    }

    long contentRevision() { return revision; }

    int textureId(CanvasTexture texture) { return texture.textureId(contentRevision(), painter); }

    /** Draws the cached surface in a regular GUI. UIBackend uses a separate world-owned cache. */
    @Override public final void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        if (screenCanvas == null) screenCanvas = new WorldUiCanvas();
        screenCanvas.render(gui, this, x, y, width, height, mouseX, mouseY, partialTick);
    }

    /** Logical bounds shared by layout and optional GuiEventListener implementations. */
    @Override public ScreenRectangle getRectangle() { return new ScreenRectangle(x, y, width, height); }

    @Override public int getX() { return x; }
    @Override public int getY() { return y; }
    @Override public int getWidth() { return width; }
    @Override public int getHeight() { return height; }
    @Override public void setX(int x) { this.x = x; }
    @Override public void setY(int y) { this.y = y; }
    @Override public void visitWidgets(Consumer<AbstractWidget> consumer) {}

    /** Releases the screen cache. A later screen draw recreates it. Use UIBackend.removeRenderable for world panels. */
    @Override public void close() {
        if (screenCanvas != null) screenCanvas.close();
        screenCanvas = null;
    }
}
