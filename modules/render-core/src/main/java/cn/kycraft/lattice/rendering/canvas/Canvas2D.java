package cn.kycraft.lattice.rendering.canvas;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Antialiased drawing in logical pixels, with the origin at the top left and positive Y down.
 * Colors are straight 0xAARRGGBB, composited source-over. Use this context only on the calling
 * thread inside the paint callback. Each paint starts with a transparent background and fresh state.
 */
public final class Canvas2D {
    private final int width;
    private final int height;
    private final Deque<Graphics2D> stack = new ArrayDeque<>();
    private Graphics2D graphics;

    private Canvas2D(BufferedImage target, int width, int height) {
        this.width = width;
        this.height = height;
        graphics = target.createGraphics();
        graphics.setComposite(AlphaComposite.Clear);
        graphics.fillRect(0, 0, target.getWidth(), target.getHeight());
        graphics.setComposite(AlphaComposite.SrcOver);
        graphics.scale((double) target.getWidth() / width, (double) target.getHeight() / height);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    }

    /**
     * Paints a caller-owned premultiplied ARGB image at an integer number of pixels per logical pixel.
     * @throws IllegalArgumentException for nonpositive dimensions or scale, or an oversized raster
     */
    public static BufferedImage render(int width, int height, int pixelRatio, Consumer<Canvas2D> painter) {
        validateSize(width, height, pixelRatio);
        BufferedImage image = new BufferedImage(width * pixelRatio, height * pixelRatio, BufferedImage.TYPE_INT_ARGB_PRE);
        paint(image, width, height, painter);
        return image;
    }

    /**
     * Checks logical dimensions before allocating a canvas or scheduling its first paint.
     * @throws IllegalArgumentException for nonpositive values or more pixels than an int array can hold
     */
    public static void validateSize(int width, int height, int pixelRatio) {
        if (width <= 0 || height <= 0 || pixelRatio <= 0
                || (long) width * height > Integer.MAX_VALUE / pixelRatio / pixelRatio) {
            throw new IllegalArgumentException("Invalid canvas dimensions or pixel ratio");
        }
    }

    /**
     * Clears and repaints a borrowed image, mapping the logical extent onto the whole raster.
     * Use an alpha-capable target to preserve transparency. A failed painter may leave partial pixels.
     * @throws IllegalArgumentException for nonpositive logical dimensions
     */
    public static void paint(BufferedImage target, int width, int height, Consumer<Canvas2D> painter) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid canvas dimensions");
        Objects.requireNonNull(painter);
        Canvas2D canvas = new Canvas2D(target, width, height);
        try {
            painter.accept(canvas);
        } finally {
            while (!canvas.stack.isEmpty()) canvas.restore();
            canvas.graphics.dispose();
            canvas.graphics = null;
        }
    }

    /** Logical width before any local transform. */
    public int width() { return width; }

    /** Logical height before any local transform. */
    public int height() { return height; }

    /** Pushes the current transform, clip and opacity for a later {@link #restore()}. */
    public void save() {
        Graphics2D parent = context();
        graphics = (Graphics2D) parent.create();
        stack.push(parent);
    }

    /** Restores the last saved state. Throws IllegalStateException for an unmatched restore. */
    public void restore() {
        if (stack.isEmpty()) throw new IllegalStateException("Canvas restore without save");
        graphics.dispose();
        graphics = stack.pop();
    }

    /** Moves the local origin in current logical units. */
    public void translate(double x, double y) { context().translate(x, y); }

    /** Scales local coordinates and stroke widths about the local origin. */
    public void scale(double x, double y) { context().scale(x, y); }

    /** Rotates clockwise about the local origin, in radians. */
    public void rotate(double radians) { context().rotate(radians); }

    /** Sets the opacity multiplier for subsequent drawing. Values outside [0, 1] are rejected. */
    public void alpha(float opacity) {
        if (!Float.isFinite(opacity)) throw new IllegalArgumentException("Non-finite opacity");
        context().setComposite(AlphaComposite.SrcOver.derive(opacity));
    }

    /** Intersects the current clip with a shape in local coordinates, including a Path2D. */
    public void clip(Shape shape) { context().clip(Objects.requireNonNull(shape)); }

    /** Intersects the clip with a local rectangle specified by its top left and extent. */
    public void clipRect(double x, double y, double width, double height) {
        clip(new Rectangle2D.Double(x, y, width, height));
    }

    /** Erases a local rectangle within the current clip, independent of opacity. */
    public void clearRect(double x, double y, double width, double height) {
        Graphics2D g = context();
        Composite previous = g.getComposite();
        try {
            g.setComposite(AlphaComposite.Clear);
            g.fill(new Rectangle2D.Double(x, y, width, height));
        } finally {
            g.setComposite(previous);
        }
    }

    /** Fills a local shape using its winding rule, with a solid color, gradient or texture paint. */
    public void fill(Shape shape, Paint paint) {
        Graphics2D g = context();
        g.setPaint(Objects.requireNonNull(paint));
        g.fill(shape);
    }

    /** Fills a local shape or path with an ARGB color. */
    public void fill(Shape shape, int argb) { fill(shape, new Color(argb, true)); }

    /** Draws a centered stroke with round caps and joins. Width must be positive in local units. */
    public void stroke(Shape shape, float lineWidth, int argb) {
        if (!Float.isFinite(lineWidth) || lineWidth <= 0) throw new IllegalArgumentException("Invalid stroke width");
        Graphics2D g = context();
        g.setStroke(new BasicStroke(lineWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(argb, true));
        g.draw(shape);
    }

    /** Fills a rectangle from its top left in logical pixels. */
    public void fillRect(double x, double y, double width, double height, int argb) {
        fill(new Rectangle2D.Double(x, y, width, height), argb);
    }

    /** Outlines a rectangle, centering the stroke on its edges. */
    public void strokeRect(double x, double y, double width, double height, float lineWidth, int argb) {
        stroke(new Rectangle2D.Double(x, y, width, height), lineWidth, argb);
    }

    /** Fills a rounded rectangle with a circular corner radius in logical pixels. */
    public void fillRoundRect(double x, double y, double width, double height, double radius, int argb) {
        fill(new RoundRectangle2D.Double(x, y, width, height, radius * 2, radius * 2), argb);
    }

    /** Outlines a rounded rectangle with a circular corner radius in logical pixels. */
    public void strokeRoundRect(double x, double y, double width, double height, double radius, float lineWidth, int argb) {
        stroke(new RoundRectangle2D.Double(x, y, width, height, radius * 2, radius * 2), lineWidth, argb);
    }

    /** Draws a round-ended line between two local points. */
    public void line(double x1, double y1, double x2, double y2, float lineWidth, int argb) {
        stroke(new Line2D.Double(x1, y1, x2, y2), lineWidth, argb);
    }

    /** Fills a disk centered at (x, y). */
    public void fillCircle(double x, double y, double radius, int argb) {
        fill(new Ellipse2D.Double(x - radius, y - radius, 2 * radius, 2 * radius), argb);
    }

    /** Draws a ring centered at (x, y) with the stroke centered on the given radius. */
    public void strokeCircle(double x, double y, double radius, float lineWidth, int argb) {
        stroke(new Ellipse2D.Double(x - radius, y - radius, 2 * radius, 2 * radius), lineWidth, argb);
    }

    /** Draws an open arc around (x, y). Start and sweep are clockwise radians from the positive X axis. */
    public void strokeArc(double x, double y, double radius, double start, double sweep, float lineWidth, int argb) {
        stroke(new Arc2D.Double(x - radius, y - radius, 2 * radius, 2 * radius,
                -Math.toDegrees(start), -Math.toDegrees(sweep), Arc2D.OPEN), lineWidth, argb);
    }

    /** Draws a borrowed image into the local destination rectangle using bicubic interpolation. */
    public void drawImage(BufferedImage image, double x, double y, double width, double height) {
        AffineTransform transform = AffineTransform.getTranslateInstance(x, y);
        transform.scale(width / image.getWidth(), height / image.getHeight());
        context().drawImage(image, transform, null);
    }

    /** Returns the advance of a single line, including trailing spaces, in logical pixels. */
    public float measureText(String text, Font font) {
        return text.isEmpty() ? 0 : layout(text, font).getAdvance();
    }

    /** Draws a single line from its left baseline origin. The font size is in logical pixels. */
    public void text(String text, double x, double baseline, Font font, int argb) {
        if (text.isEmpty()) return;
        Graphics2D g = context();
        g.setColor(new Color(argb, true));
        layout(text, font).draw(g, (float) x, (float) baseline);
    }

    private TextLayout layout(String text, Font font) {
        return new TextLayout(text, font, context().getFontRenderContext());
    }

    private Graphics2D context() {
        if (graphics == null) throw new IllegalStateException("Canvas paint callback has ended");
        return graphics;
    }
}
