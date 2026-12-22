# Drawing text and shapes with Canvas2D

A 240 × 64 panel at pixel ratio 4 has a 960 × 256 texture. Layout, font sizes, stroke widths and pointer coordinates stay in logical pixels. The example places the top left at (10, 65, 20) and spans 2.4 × 0.64 blocks. Positive X points right and the negative Y scale maps downward drawing to world space.

```java
import cn.kycraft.lattice.rendering.canvas.Canvas2D;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.CanvasPanel;
import org.joml.Matrix4f;

import java.awt.Font;
import java.util.function.Consumer;

// Inside a client setup method
Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 18);
Consumer<Canvas2D> paint = canvas -> {
    canvas.fillRoundRect(0, 0, 240, 64, 8, 0xF0132334);
    canvas.strokeCircle(32, 32, 18, 1.5f, 0xFF56ECC0);
    canvas.strokeArc(32, 32, 13, 0, Math.PI * 1.5, 2, 0xFFFFFFFF);
    String label = "Platform 2";
    double x = 148 - canvas.measureText(label, font) / 2;
    canvas.text(label, x, 38, font, 0xFFFFFFFF);
};
CanvasPanel panel = new CanvasPanel(240, 64, 4, paint);
Matrix4f placement = new Matrix4f().translation(10, 65, 20).scale(0.01f, -0.01f, 1);
Constants.UI_BACKEND.addRenderable(panel, placement);
```

Run panel operations on the client render thread. Keep the panel reference. Call `panel.invalidate()` when data read by the painter changes. Each visible cache repaints once on its next draw. Update placement with `Constants.UI_BACKEND.setTransform(panel, placement)`. Call `Constants.UI_BACKEND.removeRenderable(panel)` when the world display ends to free its texture.

In a regular Minecraft `Screen`, set the position with `panel.setX(12)` and `panel.setY(20)` in `init()`. Use `addRenderableOnly(panel)` for display-only panels. Call `panel.close()` in `removed()` to release the screen cache. The world and screen own separate caches.

For input, implement `GuiEventListener` on a `CanvasPanel` subclass and handle `isMouseOver`, focus and the input events you need. In the world, `UIBackend.addRenderable` registers the listener automatically. On a regular `Screen`, also implement `NarratableEntry` and call `addRenderableWidget(panel)` to register both rendering and input, or forward events from the screen yourself. Subtract `getX()` and `getY()` from event coordinates to get panel-local coordinates.

## Drawing and fonts

The painter starts with a clear surface and runs synchronously. Use the context within the callback. Colors are straight `0xAARRGGBB`. Text uses a baseline and `measureText` returns the advance of one line. Angles use clockwise radians. Use `save()` and `restore()` around transforms, clips and opacity. For Bézier curves pass a `Path2D` to `stroke` or `fill`. The latter also accepts a gradient paint.

For consistent Chinese glyphs, bundle a suitable font in `assets/example/font/station.ttf`. Load it once per resource reload from a Minecraft `ResourceManager resources`, handle `IOException` and `FontFormatException`, and invalidate affected panels after replacing the font.

```java
Font stationFont;
try (java.io.InputStream input = resources.open(
        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("example", "font/station.ttf"))) {
    stationFont = Font.createFont(Font.TRUETYPE_FONT, input).deriveFont(18f);
}
```

## Resolution and reuse

`Canvas2D.render(240, 64, 4, paint)` in `render-core` returns a caller-owned premultiplied ARGB image using Java2D. To reuse the raster, call `Canvas2D.paint(image, 240, 64, paint)`. For direct OpenGL use, `CanvasTexture` in `render-opengl` owns a mipmapped texture with the top row at V=0. Pass a revision to `textureId(revision, paint)` and close it on the owning GL context.

Choose a ratio near the largest expected screen footprint. At 4× each repaint rasterizes and uploads 16 times as many pixels as at 1×. Each 240 × 64 panel at 4× uses about 0.94 MiB of CPU pixel data and 1.25 MiB of GPU texture data including mipmaps per cache. A repaint uploads the entire raster and regenerates the mip chain. Static panels reuse the uploaded texture. The mip chain smooths distant views. Enlarging beyond the texture resolution softens details.

When running a standalone GLFW application on macOS, pass `-Djava.awt.headless=true` at startup so GLFW owns the AppKit event loop. The Lattice rendering harness supplies this flag.
