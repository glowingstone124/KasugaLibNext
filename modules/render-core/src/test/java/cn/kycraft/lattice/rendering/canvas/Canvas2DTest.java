package cn.kycraft.lattice.rendering.canvas;

import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class Canvas2DTest {
    @Test void pixelRatioChangesResolutionButPreservesLayoutAndAntialiasing() {
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
        float[] widths = new float[2];
        for (int ratio : new int[]{1, 4}) {
            BufferedImage image = Canvas2D.render(128, 40, ratio, canvas -> {
                String label = "Platform 21";
                widths[ratio == 1 ? 0 : 1] = canvas.measureText(label, font);
                assertEquals(0, canvas.measureText("", font));
                assertTrue(canvas.measureText(label + " ", font) > canvas.measureText(label, font));
                canvas.text(label, 4, 23, font, 0xFFFFFFFF);
                canvas.strokeCircle(108, 20, 13.25, 1.5f, 0xFFFFFFFF);
            });
            assertEquals(128 * ratio, image.getWidth());
            assertEquals(40 * ratio, image.getHeight());
            assertTrue(partialAlpha(image, 0, 92 * ratio) > 10, "text edge coverage");
            assertTrue(partialAlpha(image, 92 * ratio, image.getWidth()) > 10, "circle edge coverage");
            assertEquals(0, image.getRGB(108 * ratio, 20 * ratio));
        }
        assertEquals(widths[0], widths[1], .15f);
    }

    private static int partialAlpha(BufferedImage image, int left, int right) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = left; x < right; x++) {
                int alpha = image.getRGB(x, y) >>> 24;
                if (alpha > 0 && alpha < 255) count++;
            }
        }
        return count;
    }

    @Test void transformClipAndOpacityAreScopedAndRepaintClearsOldPixels() {
        BufferedImage image = Canvas2D.render(16, 16, 2, canvas -> {
            canvas.save();
            canvas.translate(8, 4);
            canvas.rotate(Math.PI / 2);
            canvas.clipRect(0, 0, 4, 4);
            canvas.alpha(.5f);
            canvas.fillRect(0, 0, 10, 10, 0x80FF0000);
            canvas.clearRect(1, 1, 2, 2);
            canvas.restore();
            canvas.fillRect(0, 0, 2, 2, 0xFF123456);
        });
        assertEquals(0xFF123456, image.getRGB(1, 1));
        assertEquals(0x40FF0000, image.getRGB(15, 9));
        assertEquals(0, image.getRGB(12, 12));
        assertEquals(0, image.getRGB(5, 9));
        Canvas2D.paint(image, 16, 16, canvas -> canvas.fillCircle(12, 12, 2, 0xFF00FF00));
        assertEquals(0, image.getRGB(1, 1));
        assertEquals(0xFF00FF00, image.getRGB(24, 24));
    }

    @Test void clockwiseArcAndBezierPathUseTheSameTopLeftCoordinates() {
        BufferedImage image = Canvas2D.render(32, 32, 2, canvas -> {
            canvas.strokeArc(16, 16, 10, 0, Math.PI / 2, 2, 0xFF00FF00);
            Path2D.Double shape = new Path2D.Double();
            shape.moveTo(1, 1);
            shape.curveTo(9, 1, 9, 9, 1, 9);
            shape.closePath();
            canvas.fill(shape, 0xFF0000FF);
        });
        assertEquals(0xFF00FF00, image.getRGB(46, 46));
        assertEquals(0, image.getRGB(46, 18));
        assertEquals(0xFF0000FF, image.getRGB(6, 10));
    }

    @Test void failedPaintInvalidatesLeakedContextsAndRejectsInvalidDimensions() {
        AtomicReference<Canvas2D> leaked = new AtomicReference<>();
        assertThrows(IllegalStateException.class, () -> Canvas2D.render(8, 8, 1, canvas -> {
            canvas.save();
            leaked.set(canvas);
            throw new IllegalStateException("Painter failed");
        }));
        assertThrows(IllegalStateException.class, () -> leaked.get().save());
        assertThrows(IllegalStateException.class, () -> Canvas2D.render(1, 1, 1, Canvas2D::restore));
        assertThrows(IllegalArgumentException.class, () -> Canvas2D.render(1, 1, 0, canvas -> {}));
        assertThrows(IllegalArgumentException.class, () -> Canvas2D.render(100_000, 100_000, 4, canvas -> {}));
    }
}
