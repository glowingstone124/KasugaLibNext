package cn.kycraft.lattice.rendering.models.mc.backend.ui;

import cn.kycraft.lattice.rendering.models.mc.util.RayTracingHelper;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Routes client-thread input in GUI-screen pixels to the local coordinate systems of world panels.
 * For each rendered frame, call {@link #beginFrame}, register the panel rectangles using their draw
 * transforms, then call {@link #endFrame}. Hover selects the nearest eligible surface; the first
 * registered wins an exact distance tie. A click can give a panel keyboard focus independently
 * of hover, while each accepted mouse button stays with its own listener through a drag.
 *
 * <p>A new router has no panels, focus or captures. Its initial picking reach is five view-space
 * units from the pointer ray's near-plane origin. Screen coordinates use a top-left origin.
 */
public final class WorldUiInputRouter {
    private final Map<GuiEventListener, Surface> surfaces = new LinkedHashMap<>();
    private final Map<Integer, Capture> buttons = new LinkedHashMap<>();
    private final Map<PhysicalKey, KeyCapture> keys = new LinkedHashMap<>();
    private ScreenPointerProjection projection;
    private GuiEventListener hovered;
    private GuiEventListener keyboardFocus;
    private Vector2f hoverPosition;
    private final Vector3f rayOrigin = new Vector3f();
    private final Vector3f rayDirection = new Vector3f();
    private boolean validRay;
    private boolean pointerInside;
    private boolean resetting;
    private double viewportWidth;
    private double viewportHeight;
    private float maxDistance = 5;

    /**
     * Sets the inclusive reach used by hover picking and {@link #distanceOn}. The distance is measured
     * along the normalized view-space ray from the projection's near plane, including for off-center
     * picks. Captured drags and {@link #positionOn} continue to use the panel plane beyond this reach.
     *
     * @param distance finite, positive maximum distance in view-space units
     * @throws IllegalArgumentException if the distance is not finite and strictly positive
     */
    public void setMaxDistance(float distance) {
        if (!(distance > 0) || !Float.isFinite(distance)) throw new IllegalArgumentException("Invalid UI reach");
        maxDistance = distance;
    }

    /**
     * Starts a new set of surfaces and snapshots the projection actually used to render them.
     * Initializes the ray from the GUI position; a non-finite pointer yields no valid ray. Hover and captures are
     * reconciled at {@link #endFrame} after the panels have registered again. An invalid
     * projection or viewport resets input and balances active captures before reporting the error.
     *
     * @param projection finite, invertible view-to-clip matrix for this frame, with a finite inverse
     * @param width positive, finite viewport width in GUI pixels
     * @param height positive, finite viewport height in GUI pixels
     * @param mouseX pointer X from the left edge in GUI pixels
     * @param mouseY pointer Y from the top edge in GUI pixels
     * @throws IllegalArgumentException if the viewport or projection cannot define a valid frame
     */
    public void beginFrame(Matrix4fc projection, double width, double height, double mouseX, double mouseY) {
        surfaces.clear();
        try {
            this.projection = new ScreenPointerProjection(projection, width, height);
        } catch (IllegalArgumentException exception) {
            reset();
            throw exception;
        }
        viewportWidth = width;
        viewportHeight = height;
        updateRay(mouseX, mouseY);
    }

    /**
     * Registers the zero-origin rectangle of a panel for this frame. Equivalent to
     * {@code addSurface(listener, localToView, 0, 0, width, height)}.
     *
     * @param listener panel receiving input
     * @param localToView complete local-to-view draw transform, including its host model-view
     * @param width rectangle width in panel-local pixels
     * @param height rectangle height in panel-local pixels
     */
    public void addSurface(GuiEventListener listener, Matrix4fc localToView, int width, int height) {
        addSurface(listener, localToView, 0, 0, width, height);
    }

    /**
     * Registers a rectangle in its panel's local XY plane using a copy of the draw transform.
     * The left and top edges are inclusive; the right and bottom are exclusive. Callback
     * coordinates remain relative to the panel's axes, not the rectangle's upper-left corner.
     * A valid second registration replaces the same listener's geometry without changing tie order.
     * An empty rectangle or a non-finite, non-affine or singular matrix leaves registration unchanged.
     *
     * @param listener panel receiving input
     * @param localToView complete local-to-view draw transform, including its host model-view
     * @param x local X of the inclusive left edge, in pixels
     * @param y local Y of the inclusive top edge, in pixels
     * @param width rectangle width in panel-local pixels
     * @param height rectangle height in panel-local pixels
     */
    public void addSurface(GuiEventListener listener, Matrix4fc localToView, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0 || !localToView.isFinite() || !localToView.isAffine()
                || localToView.determinant() == 0) return;
        surfaces.put(listener, new Surface(new Matrix4f(localToView), x, y, width, height));
    }

    /**
     * Intersects the current ray with the listener's plane and returns panel-local coordinates.
     * This geometric query also works beyond the rectangle, the viewport and the picking reach;
     * captured drags use it to follow a pointer that has left the panel.
     *
     * @param listener panel whose current-frame transform defines the plane
     * @return a new vector in panel-local pixels, or {@code null} if the panel is absent or the ray
     *     has no valid forward intersection
     */
    public @Nullable Vector2f positionOn(GuiEventListener listener) {
        Hit hit = project(surfaces.get(listener));
        return hit == null ? null : hit.position;
    }

    /**
     * Projects a point on a registered panel through its current transform and frame projection.
     * The result can lie outside the panel or viewport; the pointer position and picking reach are
     * not consulted.
     *
     * @param listener panel whose current-frame transform defines the plane
     * @param localX panel-local horizontal coordinate in pixels
     * @param localY panel-local vertical coordinate in pixels
     * @return a new vector in top-left-origin GUI pixels, or {@code null} for missing geometry or
     *     projection, non-finite input or clip coordinates, or a nonpositive homogeneous clip W
     */
    public @Nullable Vector2f screenPosition(GuiEventListener listener, float localX, float localY) {
        var surface=surfaces.get(listener);
        if(surface==null||projection==null||!Float.isFinite(localX)||!Float.isFinite(localY))return null;
        return projection.project(surface.transform.transformPosition(new Vector3f(localX,localY,0)));
    }

    /**
     * Finishes registration even if the pointer has not moved. Releases button captures and keyboard
     * focus for panels omitted from this frame, then recomputes hover and dispatches movement and
     * captured drag deltas using the newly registered geometry.
     */
    public void endFrame() {
        for (var entry : Map.copyOf(buttons).entrySet()) {
            if (!surfaces.containsKey(entry.getValue().listener)) releaseCapture(entry.getKey());
        }
        if (keyboardFocus != null && !surfaces.containsKey(keyboardFocus)) setKeyboardFocus(null);
        dispatchMove();
    }

    /**
     * Updates the ray and dispatches local pointer coordinates. A panel losing hover receives
     * {@code mouseMoved(-1, -1)}. A captor can still receive deltas outside its rectangle or the
     * viewport while its plane can be intersected; unchanged local coordinates cause no drag event.
     *
     * @param x pointer X from the left edge in GUI pixels
     * @param y pointer Y from the top edge in GUI pixels
     */
    public void move(double x, double y) {
        updateRay(x, y);
        dispatchMove();
    }

    private void updateRay(double x, double y) {
        validRay = projection != null && projection.ray(x, y, rayOrigin, rayDirection);
        pointerInside = x >= 0 && y >= 0 && x < viewportWidth && y < viewportHeight;
    }

    private void dispatchMove() {
        GuiEventListener next = null;
        Hit closest = null;
        for (var entry : surfaces.entrySet()) {
            Hit hit = project(entry.getValue());
            if (pointerInside && hit != null && hit.distance <= maxDistance && entry.getValue().contains(hit.position)
                    && (closest == null || hit.distance < closest.distance)) {
                next = entry.getKey();
                closest = hit;
            }
        }
        GuiEventListener previous = hovered;
        hovered = next;
        hoverPosition = closest == null ? null : closest.position;
        if (previous != null && previous != next) previous.mouseMoved(-1, -1);
        if (next != null && hovered == next && hoverPosition != null) next.mouseMoved(hoverPosition.x, hoverPosition.y);

        for (var entry : Map.copyOf(buttons).entrySet()) {
            Capture capture = entry.getValue();
            if (buttons.get(entry.getKey()) != capture) continue;
            Vector2f position = positionOn(capture.listener);
            if (position == null) continue;
            float dx = position.x - capture.position.x;
            float dy = position.y - capture.position.y;
            capture.position.set(position);
            if (dx != 0 || dy != 0) capture.listener.mouseDragged(position.x, position.y, entry.getKey(), dx, dy);
        }
    }

    /**
     * Updates hover at the given position and focuses the hit panel. A hit replaces any previous
     * capture for this button; the new panel keeps the button for drag and release if it accepts the
     * click. A miss leaves the existing keyboard focus and button capture in place.
     *
     * @param x pointer X from the left edge in GUI pixels
     * @param y pointer Y from the top edge in GUI pixels
     * @param button mouse button identifier passed to the listener
     * @return whether a panel was hit, even if it declined the click or was removed by a callback
     */
    public boolean press(double x, double y, int button) {
        move(x, y);
        if (hovered == null) return false;
        GuiEventListener target = hovered;
        Vector2f position = new Vector2f(hoverPosition);
        releaseCapture(button);
        setKeyboardFocus(target);
        if (keyboardFocus != target || !surfaces.containsKey(target)) return true;
        // Install ownership before invoking user code, so removal/closing from a callback can cancel it.
        Capture capture = new Capture(target, position);
        buttons.put(button, capture);
        boolean accepted = target.mouseClicked(position.x, position.y, button);
        if (!accepted) buttons.remove(button, capture);
        return true;
    }

    /**
     * Updates the pointer, then releases the captured button at its last projectable local position,
     * regardless of which panel is now hovered. The capture is consumed before calling the listener.
     *
     * @param x pointer X from the left edge in GUI pixels
     * @param y pointer Y from the top edge in GUI pixels
     * @param button mouse button identifier to release
     * @return whether the router delivered a release to an existing captor, independently of its reply
     */
    public boolean release(double x, double y, int button) {
        move(x, y);
        return releaseCapture(button);
    }

    private boolean releaseCapture(int button) {
        Capture capture = buttons.remove(button);
        if (capture == null) return false;
        capture.listener.mouseReleased(capture.position.x, capture.position.y, button);
        return true;
    }

    /**
     * Refreshes hover and sends both scroll deltas to the hit listener at the local pointer position.
     * Scroll follows hover, independently of the focused panel and any button captures.
     *
     * @param x pointer X from the left edge in GUI pixels
     * @param y pointer Y from the top edge in GUI pixels
     * @param deltaX horizontal scroll delta forwarded to the panel
     * @param deltaY vertical scroll delta forwarded to the panel
     * @return whether the pointer targeted a panel, independently of its scroll callback's reply
     */
    public boolean scroll(double x, double y, double deltaX, double deltaY) {
        move(x, y);
        if (hovered == null) return false;
        hovered.mouseScrolled(hoverPosition.x, hoverPosition.y, deltaX, deltaY);
        return true;
    }

    /**
     * Forwards a key press or repeat to the keyboard-focused panel. The first press for each
     * {@code (key, scanCode)} pair records an owner for the corresponding release, even if the panel
     * declines the press; repeats do not replace that record.
     *
     * @param key key identifier supplied by the input backend
     * @param scanCode physical scan code, also distinguishing keys with the same key identifier
     * @param modifiers modifier flags accompanying this press or repeat
     * @return the panel's response, or {@code false} if there is no keyboard focus
     */
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (keyboardFocus == null) return false;
        GuiEventListener target = keyboardFocus;
        keys.putIfAbsent(new PhysicalKey(key, scanCode), new KeyCapture(target, scanCode, modifiers));
        return target.keyPressed(key, scanCode, modifiers);
    }

    /**
     * Removes ownership of the key/scan-code pair and forwards its release to the recorded listener.
     * A key already released during a focus change has no remaining owner.
     *
     * @param key key identifier supplied by the input backend
     * @param scanCode physical scan code paired with the original press
     * @param modifiers modifier flags at release time
     * @return the recorded listener's response, or {@code false} if this pair has no owner
     */
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        KeyCapture capture = keys.remove(new PhysicalKey(key, scanCode));
        return capture != null && capture.listener.keyReleased(key, scanCode, modifiers);
    }

    /**
     * Sends one UTF-16 code unit to the keyboard-focused panel. Text input follows keyboard focus,
     * not mouse hover or an individual physical key's capture.
     *
     * @param character UTF-16 code unit supplied by the input backend
     * @param modifiers modifier flags accompanying the text input
     * @return the panel's response, or {@code false} if there is no keyboard focus
     */
    public boolean charTyped(char character, int modifiers) {
        return keyboardFocus != null && keyboardFocus.charTyped(character, modifiers);
    }

    private void setKeyboardFocus(@Nullable GuiEventListener target) {
        if (keyboardFocus == target) return;
        GuiEventListener previous = keyboardFocus;
        keyboardFocus = target;
        for (var entry : Map.copyOf(keys).entrySet()) {
            KeyCapture capture = keys.remove(entry.getKey());
            if (capture != null) capture.listener.keyReleased(entry.getKey().key, capture.scanCode, capture.modifiers);
        }
        if (previous != null) clearFocusChain(previous);
        if (target != null && keyboardFocus == target) target.setFocused(true);
    }

    private static void clearFocusChain(GuiEventListener root) {
        Set<GuiEventListener> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        GuiEventListener current = root;
        while (current != null && visited.add(current)) {
            GuiEventListener next = null;
            if (current instanceof ContainerEventHandler container) {
                next = container.getFocused();
                container.setFocused((GuiEventListener) null);
            }
            current.setFocused(false);
            current = next;
        }
    }

    /**
     * Returns the panel selected by the most recent hover dispatch.
     *
     * @return the nearest in-bounds, in-reach panel while the pointer is inside the viewport, or
     *     {@code null} when there is no hovered panel
     */
    public @Nullable GuiEventListener hovered() { return hovered; }
    /**
     * Returns the root listener that receives key and character input independently of mouse hover.
     *
     * @return the focused panel, or {@code null} when there is no keyboard focus
     */
    public @Nullable GuiEventListener keyboardFocus() { return keyboardFocus; }
    /**
     * Releases tracked keys with their saved press-time modifiers and clears the focused listener
     * and its nested focus chain. Clearing keyboard focus leaves mouse-button captures untouched.
     */
    public void clearKeyboardFocus() { setKeyboardFocus(null); }
    /**
     * Returns the panel-local pointer position associated with the last hover dispatch.
     *
     * @return a copy in local pixels, or {@code null} when no panel is hovered
     */
    public @Nullable Vector2f hoverPosition() { return hoverPosition == null ? null : new Vector2f(hoverPosition); }

    /**
     * Measures the forward ray intersection for one registered rectangle using the current projection.
     * This tests the rectangle and picking reach, independently of the viewport bounds or any nearer panel.
     *
     * @param listener panel whose current-frame rectangle is tested
     * @return distance from the ray origin in view-space units when the rectangle is hit within reach,
     *     or {@link Float#MAX_VALUE} otherwise
     */
    public float distanceOn(GuiEventListener listener) {
        Hit hit = project(surfaces.get(listener));
        Surface surface = surfaces.get(listener);
        return hit != null && hit.distance <= maxDistance && surface.contains(hit.position)
                ? hit.distance : Float.MAX_VALUE;
    }

    /**
     * Unregisters a panel immediately. Releases its held mouse buttons, sends the hover-exit position
     * if it was hovered, and clears its keyboard focus and tracked keys if it was focused.
     *
     * @param listener panel to detach from input routing
     */
    public void remove(GuiEventListener listener) {
        surfaces.remove(listener);
        for (var entry : Map.copyOf(buttons).entrySet()) {
            if (entry.getValue().listener == listener) releaseCapture(entry.getKey());
        }
        if (hovered == listener) {
            hovered = null;
            hoverPosition = null;
            listener.mouseMoved(-1, -1);
        }
        if (keyboardFocus == listener) setKeyboardFocus(null);
    }

    /**
     * Clears frame geometry, projection and hover, balances captured button and key releases, and
     * clears the focused widget chain. Call when a screen is replaced, the window loses focus or the
     * world disconnects. The configured picking reach is retained for the next frame.
     */
    public void reset() {
        if (resetting) return;
        resetting = true;
        GuiEventListener previous = hovered;
        hovered = null;
        hoverPosition = null;
        projection = null;
        validRay = false;
        pointerInside = false;
        surfaces.clear();
        try {
            for (int button : Map.copyOf(buttons).keySet()) releaseCapture(button);
            setKeyboardFocus(null);
            if (previous != null) previous.mouseMoved(-1, -1);
        } finally {
            resetting = false;
        }
    }

    private @Nullable Hit project(@Nullable Surface surface) {
        if (!validRay || surface == null) return null;
        Vector3f point = new Vector3f();
        float distance = RayTracingHelper.intersectRayWithPlane(rayOrigin, rayDirection,
                surface.transform, surface.normal, point, true);
        if (distance < 0 || !Float.isFinite(distance)) return null;
        surface.inverse.transformPosition(point);
        return point.isFinite() ? new Hit(new Vector2f(point.x, point.y), distance) : null;
    }

    private static final class Surface {
        final Matrix4f transform;
        final Matrix4f inverse;
        final Matrix3f normal;
        final int x;
        final int y;
        final int width;
        final int height;
        Surface(Matrix4f transform, int x, int y, int width, int height) {
            this.transform = transform;
            inverse = new Matrix4f(transform).invert();
            normal = transform.normal(new Matrix3f());
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
        boolean contains(Vector2f position) {
            return position.x >= x && position.y >= y && position.x < (double) x + width && position.y < (double) y + height;
        }
    }

    private record Hit(Vector2f position, float distance) {}
    private record Capture(GuiEventListener listener, Vector2f position) {}
    private record PhysicalKey(int key, int scanCode) {}
    private record KeyCapture(GuiEventListener listener, int scanCode, int modifiers) {}
}
