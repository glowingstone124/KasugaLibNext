package cn.kycraft.lattice.rendering.models.mc.backend.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CanvasPanelTest {
    @Test void snapshotKeepsTheOriginalImageUntilIndependentlyInvalidated() {
        CanvasPanel panel = new CanvasPanel(320, 120, 2, canvas -> fail("unexpected paint"));
        panel.setX(19);
        panel.setY(-8);
        panel.invalidate();
        long original = panel.contentRevision();
        CanvasPanel image = panel.displayCopy(canvas -> fail("unexpected paint"));

        panel.invalidate();
        panel.setX(5);
        assertEquals(19, image.getX());
        assertEquals(-8, image.getY());
        assertEquals(320, image.getWidth());
        assertEquals(120, image.getHeight());
        assertEquals(2, image.pixelRatio());
        assertEquals(original, image.contentRevision());
        assertNotEquals(original, panel.contentRevision());

        image.invalidate();
        assertNotEquals(original, image.contentRevision());
        assertNotEquals(panel.contentRevision(), image.contentRevision());
    }
}
