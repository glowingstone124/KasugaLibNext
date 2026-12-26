package cn.kycraft.lattice.rendering.models.mc.backend.ui;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.gl.RgbaReadback;
import cn.kycraft.lattice.rendering.output.mc.HeadlessClient;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import javax.imageio.ImageIO;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;

/** Opt-in hidden real-client regression; requires an isolated quick-play world. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class WorldUiInputSmokeTest {
    private static final boolean ENABLED = Boolean.getBoolean("lattice.testWorldUiInput");
    private static final long START = System.nanoTime();
    private static final LinkedHashMap<String, Object> REPORT = new LinkedHashMap<>();
    private static Panel panel;
    private static TestCanvasPanel canvasPanel;
    private static Matrix4f visiblePlacement;
    private static int warmup, stage, paints;
    private static byte[] baseline;
    private static boolean finished;
    private WorldUiInputSmokeTest() {}

    @SubscribeEvent public static void before(RenderFrameEvent.Pre event) {
        if (!ENABLED || finished) return;
        var mc = Minecraft.getInstance();
        if (System.nanoTime() - START > 120_000_000_000L) {
            finish(new IllegalStateException("World UI smoke timeout at stage " + stage)); return;
        }
        if (mc.level == null || mc.player == null || mc.getOverlay() != null || ++warmup < 60) return;
        try {
            check(HeadlessClient.enabled(), "Use the hidden client launcher");
            check(GLFW.glfwGetWindowAttrib(mc.getWindow().getWindow(), GLFW.GLFW_VISIBLE) == GLFW.GLFW_FALSE,
                    "Test window became visible");
            // Hidden windows do not receive OS focus. This affects only this isolated client.
            mc.setWindowActive(true);
            if (panel != null) return;
            mc.setScreen(null);
            Font label = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
            canvasPanel = new TestCanvasPanel(label);
            canvasPanel.setX(176);
            canvasPanel.setY(28);
            panel = new Panel();
            panel.init(mc, 320, 180);
            var camera = mc.gameRenderer.getMainCamera();
            var center = camera.getPosition().add(camera.getLookVector().x * 2.5,
                    camera.getLookVector().y * 2.5, camera.getLookVector().z * 2.5);
            Matrix4f placement = new Matrix4f()
                    .translation((float) center.x, (float) center.y, (float) center.z)
                    .rotate(camera.rotation()).scale(.006f, -.006f, 1).translate(-160, -90, 0);
            Constants.UI_BACKEND.addRenderable(panel, placement);
            visiblePlacement = new Matrix4f(placement).translate(-78, 162, 0);
            Constants.UI_BACKEND.addRenderable(canvasPanel, new Matrix4f(visiblePlacement).translate(10000, 0, 0));
        } catch (Exception failure) { finish(failure); }
    }

    @SubscribeEvent public static void after(RenderFrameEvent.Post event) {
        if (!ENABLED || finished || panel == null) return;
        try {
            if (stage == 0) {
                check(paints == 1, "Offscreen world canvas should not paint, got " + paints);
                Constants.UI_BACKEND.setTransform(canvasPanel, visiblePlacement);
                check(panel.mouseClicked(188, 40, 0) && canvasPanel.isFocused(), "Screen canvas did not receive click");
                check(canvasPanel.clickX == 12 && canvasPanel.clickY == 12, "Incorrect panel-local click");
                panel.mouseReleased(188, 40, 0);
                panel.setFocused(null);
                REPORT.put("canvasPanelScreenInput", true);
                verifyKeyboard();
                verifyCanvasState(new GuiGraphics(Minecraft.getInstance(), Minecraft.getInstance().renderBuffers().bufferSource()));
                panel.capture = true;
            } else if (panel.pixels != null) {
                byte[] pixels = panel.pixels;
                panel.pixels = null;
                if (stage == 1) {
                    check(paints == 2, "Expected first visible world paint, got " + paints);
                    REPORT.put("canvasPanelOffscreenDeferred", true);
                    checkColor(pixels, 188, 40, 0xFFFF8020);
                    checkColor(pixels, 188, 56, 0xFF40C0FF);
                    // Composite white at 16/255 opacity over the screen background (0xFF18232D).
                    checkColor(pixels, 262, 36, 0xFF26313A, 1);
                    REPORT.put("canvasPanelLowAlpha", true);
                    baseline = pixels;
                    save("zero", pixels);
                    panel.z = GuiGraphics.MIN_GUI_Z;
                    canvasPanel.invalidate();
                    canvasPanel.invalidate();
                } else if (stage == 2) {
                    check(paints == 4, "Invalidations did not coalesce in both caches");
                    Constants.UI_BACKEND.removeRenderable(canvasPanel);
                    canvasPanel.invalidate();
                    check(Arrays.equals(baseline, pixels), "MIN_GUI_Z changes widget/font pixels");
                    save("min", pixels); panel.z = GuiGraphics.MAX_GUI_Z;
                } else {
                    check(Arrays.equals(baseline, pixels), "MAX_GUI_Z changes widget/font pixels");
                    check(paints == 5, "Expected only screen paint after world removal");
                    REPORT.put("canvasPanelCacheAndRemoval", true);
                    REPORT.put("canvasPanelOrientationAndColor", true);
                    save("max", pixels);
                    REPORT.put("guiDepthPixelsIdentical", true);
                    REPORT.put("testedGuiZ", new float[]{GuiGraphics.MIN_GUI_Z, 0, GuiGraphics.MAX_GUI_Z});
                    check(GL11.glGetError() == GL11.GL_NO_ERROR, "World UI GL error");
                    finish(null); return;
                }
                panel.capture = true;
            } else return;
            stage++;
        } catch (Exception failure) { finish(failure); }
    }

    private static void checkColor(byte[] pixels, int x, int y, int expected) {
        checkColor(pixels, x, y, expected, 0);
    }

    private static void checkColor(byte[] pixels, int x, int y, int expected, int tolerance) {
        int offset = 4 * ((y * panel.pixelHeight / panel.height) * panel.pixelWidth + x * panel.pixelWidth / panel.width);
        int actual = (pixels[offset + 3] & 255) << 24 | (pixels[offset] & 255) << 16
                | (pixels[offset + 1] & 255) << 8 | pixels[offset + 2] & 255;
        for (int shift = 0; shift < 32; shift += 8) {
            int difference = (actual >>> shift & 255) - (expected >>> shift & 255);
            check(Math.abs(difference) <= tolerance,
                    "Unexpected canvas pixel at " + x + "," + y + " = " + Integer.toHexString(actual));
        }
    }

    private static void verifyCanvasState(GuiGraphics gui) {
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        try {
            for (boolean enabled : new boolean[]{false, true}) {
                if (enabled) RenderSystem.enableDepthTest();
                else RenderSystem.disableDepthTest();
                int[] count = {0};
                IllegalStateException failure = new IllegalStateException("intentional painter failure");
                try (CanvasPanel probe = new CanvasPanel(8, 8, 1, canvas -> {
                    if (++count[0] == 2) throw failure;
                })) {
                    probe.render(gui, 0, 0, 0);
                    check(GL11.glIsEnabled(GL11.GL_DEPTH_TEST) == enabled, "First paint leaked depth state");
                    probe.render(gui, 0, 0, 0);
                    check(GL11.glIsEnabled(GL11.GL_DEPTH_TEST) == enabled, "Cache hit leaked depth state");
                    probe.invalidate();
                    try {
                        probe.render(gui, 0, 0, 0);
                        throw new IllegalStateException("Painter failure swallowed");
                    } catch (IllegalStateException expected) {
                        if (expected != failure) throw expected;
                    }
                    check(GL11.glIsEnabled(GL11.GL_DEPTH_TEST) == enabled, "Failed paint leaked depth state");
                }
            }
            REPORT.put("canvasPanelDepthRestored", true);
        } finally {
            if (depth) RenderSystem.enableDepthTest();
            else RenderSystem.disableDepthTest();
        }
    }

    private static void verifyKeyboard() throws Exception {
        var mc = Minecraft.getInstance();
        var backend = Constants.UI_BACKEND;
        boolean grabbed = mc.mouseHandler.isMouseGrabbed();
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_PRESS);
        check(mc.options.keyUp.isDown(), "Pre-focus gameplay key did not reach vanilla");
        var down = new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_PRESS, 0);
        UIBackend.onMouseClick(down);
        UIBackend.onMouseClick(new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_RELEASE, 0));
        check(down.isCanceled() && panel.text.isFocused() && backend.isKeyboardCaptured(), "Crosshair did not focus text");
        key(GLFW.GLFW_KEY_S, GLFW.GLFW_PRESS);
        check(!mc.options.keyUp.isDown() && !mc.options.keyDown.isDown(), "Text key leaked into movement");
        var charTyped = KeyboardHandler.class.getDeclaredMethod("charTyped", long.class, int.class, int.class);
        charTyped.setAccessible(true);
        charTyped.invoke(mc.keyboardHandler, mc.getWindow().getWindow(), (int) 'w', 0);
        charTyped.invoke(mc.keyboardHandler, mc.getWindow().getWindow(), (int) '中', 0);
        check(panel.text.getValue().equals("w中"), "Native character hook did not edit the text field");
        key(GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_PRESS);
        check(!backend.isKeyboardCaptured() && !panel.text.isFocused() && mc.screen == null, "Escape did not leave text mode");
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_REPEAT);
        key(GLFW.GLFW_KEY_S, GLFW.GLFW_REPEAT);
        check(!mc.options.keyUp.isDown() && !mc.options.keyDown.isDown(), "Held repeat resumed movement after Escape");
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_RELEASE);
        key(GLFW.GLFW_KEY_S, GLFW.GLFW_RELEASE);
        key(GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_RELEASE);
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_PRESS);
        check(mc.options.keyUp.isDown(), "Fresh gameplay press did not resume");
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_RELEASE);
        check(!mc.options.keyUp.isDown() && mc.mouseHandler.isMouseGrabbed() == grabbed && mc.screen == null,
                "Keyboard capture changed mouse ownership or left a key held");
        REPORT.put("nativeKeyboardHooks", true);
        REPORT.put("crosshairFocus", true);
        REPORT.put("escapeAndHeldKeys", true);
        REPORT.put("mouseOwnershipUnchanged", true);
    }

    private static void key(int key, int action) {
        var mc = Minecraft.getInstance();
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, GLFW.glfwGetKeyScancode(key), action, 0);
    }

    private static void save(String name, byte[] rgba) throws Exception {
        var image = new BufferedImage(panel.pixelWidth, panel.pixelHeight, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int p = (y * image.getWidth() + x) * 4;
            image.setRGB(x, y, (rgba[p + 3] & 255) << 24 | (rgba[p] & 255) << 16
                    | (rgba[p + 1] & 255) << 8 | rgba[p + 2] & 255);
        }
        var path = Minecraft.getInstance().gameDirectory.toPath().resolve("debug/world-ui-input/" + name + ".png");
        Files.createDirectories(path.getParent());
        ImageIO.write(image, "PNG", path.toFile());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void finish(Exception failure) {
        if (finished) return;
        finished = true;
        var mc = Minecraft.getInstance();
        try {
            if (panel != null) Constants.UI_BACKEND.removeRenderable(panel);
            if (canvasPanel != null) {
                Constants.UI_BACKEND.removeRenderable(canvasPanel);
                canvasPanel.close();
            }
            Constants.UI_BACKEND.resetInput();
            REPORT.put("passed", failure == null);
            REPORT.put("stage", stage);
            REPORT.put("renderer", GL11.glGetString(GL11.GL_RENDERER));
            REPORT.put("failure", failure == null ? "" : failure.toString());
            var path = mc.gameDirectory.toPath().resolve("debug/world-ui-input/report.json");
            Files.createDirectories(path.getParent());
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(REPORT));
            if (failure == null) LogUtils.getLogger().info("WORLD_UI_INPUT_SMOKE_PASS {}", path);
            else LogUtils.getLogger().error("WORLD_UI_INPUT_SMOKE_FAIL", failure);
        } catch (Exception cleanup) { LogUtils.getLogger().error("World UI smoke cleanup/report failed", cleanup); }
        mc.stop();
    }

    private static final class TestCanvasPanel extends CanvasPanel implements GuiEventListener, NarratableEntry {
        private boolean focused;
        private double clickX, clickY;

        private TestCanvasPanel(Font label) {
            super(124, 40, 4, canvas -> {
                paints++;
                canvas.fillRoundRect(0, 0, 124, 40, 6, 0xFF263B50);
                canvas.fillRect(8, 6, 8, 12, 0xFFFF8020);
                canvas.fillRect(8, 22, 8, 12, 0xFF40C0FF);
                canvas.clearRect(82, 4, 8, 8);
                canvas.fillRect(82, 4, 8, 8, 0x10FFFFFF);
                canvas.text("Canvas 2D", 23, 24, label, 0xFFFFFFFF);
                canvas.strokeArc(104, 20, 11, 0, 4.5, 1.5f, 0xFF40C0FF);
            });
        }

        @Override public boolean isMouseOver(double x, double y) {
            return getRectangle().containsPoint((int) Math.floor(x), (int) Math.floor(y));
        }
        @Override public boolean mouseClicked(double x, double y, int button) {
            if (!isMouseOver(x, y)) return false;
            clickX = x - getX();
            clickY = y - getY();
            return true;
        }
        @Override public boolean isFocused() { return focused; }
        @Override public void setFocused(boolean focused) { this.focused = focused; }
        @Override public NarrationPriority narrationPriority() { return NarrationPriority.NONE; }
        @Override public void updateNarration(NarrationElementOutput output) {}
    }

    private static final class Panel extends Screen {
        private EditBox text;
        private float z;
        private boolean capture;
        private byte[] pixels;
        private int pixelWidth, pixelHeight;
        private Panel() { super(Component.literal("World UI regression")); }
        @Override protected void init() {
            addRenderableWidget(Button.builder(Component.literal("Button border"), button -> {})
                    .bounds(20, 45, 120, 20).build());
            addRenderableWidget(canvasPanel);
            text = addRenderableWidget(new EditBox(font, 110, 80, 100, 20, Component.literal("Text")));
        }
        @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
            gui.pose().pushPose();
            gui.pose().translate(0, 0, z);
            gui.fill(0, 0, width, height, 0xFF18232D);
            gui.drawString(font, "World UI / depth boundary", 20, 16, 0xFFFFFFFF);
            gui.drawString(font, "Chinese: 中文输入与阴影", 20, 120, 0xFF9DD8CE);
            super.render(gui, mouseX, mouseY, partialTick);
            gui.pose().popPose();
            if (capture) {
                gui.flush();
                int fbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                int texture = GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER,
                        GL30.GL_COLOR_ATTACHMENT0, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
                int[] viewport = new int[4];
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                pixelWidth = viewport[2]; pixelHeight = viewport[3];
                pixels = RgbaReadback.copy(new FrameTexture(fbo, texture, pixelWidth, pixelHeight));
                capture = false;
            }
        }
        @Override public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {}
    }
}
