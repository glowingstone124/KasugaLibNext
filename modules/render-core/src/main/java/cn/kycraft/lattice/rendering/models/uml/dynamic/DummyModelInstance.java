package cn.kycraft.lattice.rendering.models.uml.dynamic;

import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.AnchorModule;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A private, transform-only rig: one identity root, no vertices, meshes, materials or textures.
 * Anchors may be authored or moved at runtime without affecting any other dummy instance.
 *
 * <p>Like other model instances, this object is owned by one host thread. Use the normal root,
 * pose and tick-loop APIs to move it. A host must evaluate it before its children each frame;
 * Minecraft's {@code McDummyModels.create()} supplies automatic frame registration. Manual
 * hosts can call {@link #evaluateFrame(float, float)} or {@link #tick(float)}. Closing a group
 * detaches its children but leaves their instances and render resources owned by the caller.</p>
 */
public class DummyModelInstance extends ModelInstance {
    private final Map<ModelInstance, Attachment> children = new IdentityHashMap<>();

    /** Creates an empty transform group at the identity root pose. */
    public DummyModelInstance() {
        this(null);
    }

    /**
     * Creates an empty transform group with its own root pose.
     *
     * @param rootTransform initial root transform, copied on construction; {@code null}
     *                      starts at identity
     */
    public DummyModelInstance(@Nullable Transform rootTransform) {
        super(emptyRig(), rootTransform == null ? null : rootTransform.copy(), null, null, null, null);
    }

    private static Model emptyRig() {
        Bone root = new Bone("root", new Transform(), null);
        root.setChildren(new Bone[0]);
        Bone[] bones = {root};
        Skeleton skeleton = new Skeleton(bones, root, new Anchor[0], null, new Transform());
        return new Model(new Vertex[0], new Mesh[0], bones, skeleton,
                new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null) {
            @Override public boolean isRenderable() { return false; }
        };
    }

    /**
     * Registers a root-local anchor and requests an update of the group.
     *
     * @param name unique, nonblank anchor name
     * @param localTransform finite transform relative to the group root, copied on registration
     * @return the registered anchor definition
     * @throws IllegalArgumentException if the name is blank or already registered, or the transform
     *         is not finite
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalStateException if the group is closed
     */
    public Anchor defineAnchor(String name, Transform localTransform) {
        requireOpen();
        Transform offset = checkedCopy(localTransform);
        var skeleton = getModel().getSkeleton();
        Anchor anchor = skeleton.defineAnchor(name, skeleton.getRoot(), offset);
        forceUpdate();
        return anchor;
    }

    /**
     * Moves an existing anchor in root-local space, retaining its attached children and callbacks.
     *
     * @param name exact name of a registered anchor
     * @param localTransform new finite transform relative to the group root, copied on update
     * @throws IllegalArgumentException if the anchor is unknown or the transform is not finite
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalStateException if the group is closed
     */
    public void setAnchorTransform(String name, Transform localTransform) {
        requireOpen();
        Anchor anchor = requireAnchor(name);
        anchor.setTransform(getModel().getSkeleton().getBindingAbsolute(
                getModel().getSkeleton().getRoot()).copy().mul(checkedCopy(localTransform)));
        forceUpdate();
    }

    /**
     * Attaches a child directly at an anchor, using an identity local offset.
     *
     * @param anchorName exact name of a registered anchor
     * @param child open child instance with its root available to this group
     * @return the attachment handle that owns the child's root updates
     * @see #attach(String, ModelInstance, Transform)
     */
    public Attachment attach(String anchorName, ModelInstance child) {
        return attach(anchorName, child, new Transform());
    }

    /**
     * Drives a child's root as the evaluated anchor transform composed with the local offset.
     * The child keeps its own internal animation. Give this attachment the child's root slot
     * by closing any previous attachment or releasing any root driver first. For scope-owned
     * animation ports, compose the child root inside that scope.
     *
     * @param anchorName exact name of a registered anchor on this group
     * @param child open child instance, which may itself be a group
     * @param localOffset finite child-root transform relative to the anchor, copied on attachment
     * @return the handle installed on the child as its root driver
     * @throws IllegalArgumentException if the anchor is unknown, the offset is not finite, or
     *         the attachment would create a cycle
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if either model is closed, the child's root is owned by
     *         another driver or animation port, or the group's anchor stage is unavailable
     */
    public Attachment attach(String anchorName, ModelInstance child, Transform localOffset) {
        requireOpen();
        Objects.requireNonNull(child, "child").requireOpen();
        requireAnchor(anchorName);
        Transform offset = checkedCopy(localOffset);
        for (ModelInstance ancestor = this; ancestor != null; ancestor = parentOf(ancestor)) {
            if (ancestor == child) throw new IllegalArgumentException("Model attachments must not form a cycle");
        }
        if (child.getRootTransformDriver() != null || child.getAnimationRenderPort() != null) {
            throw new IllegalStateException("Child already has a root driver or scope-owned animation port");
        }
        Attachment attachment = new Attachment(anchorName, child, offset);
        child.setRootTransformDriver(attachment);
        children.put(child, attachment);
        if (!attachToAnchor(anchorName, attachment.callback)) {
            attachment.close();
            throw new IllegalStateException("The anchor tick module has been removed");
        }
        try {
            // Resolve the current pose immediately, including groups created after the host's
            // frame event. No animation clock is advanced by this zero-delta update.
            update();
        } catch (RuntimeException | Error failure) {
            attachment.close();
            throw failure;
        }
        return attachment;
    }

    /**
     * Detaches a direct child, leaving it open at its last root pose.
     *
     * @param child instance to detach from this group
     * @return whether the child was attached here and has been detached
     * @throws IllegalStateException if the group is closed
     */
    public boolean detach(ModelInstance child) {
        requireOpen();
        Attachment attachment = children.get(child);
        if (attachment == null) return false;
        attachment.close();
        return true;
    }

    /**
     * Counts active direct child attachments.
     *
     * @return the number of attached children
     */
    public int attachmentCount() {
        return children.size();
    }

    /**
     * Looks up the current parent group for frame scheduling. Evaluate the parent before the child.
     *
     * @param instance child instance whose root driver is inspected
     * @return the group driving the child's root, or {@code null} without a live group attachment
     */
    public static @Nullable DummyModelInstance parentOf(ModelInstance instance) {
        return instance.getRootTransformDriver() instanceof Attachment attachment && !attachment.closed
                ? attachment.parent() : null;
    }

    private Anchor requireAnchor(String name) {
        Anchor anchor = getModel().getSkeleton().getAnchor(Objects.requireNonNull(name, "name"));
        if (anchor == null) throw new IllegalArgumentException("Unknown dummy anchor: " + name);
        return anchor;
    }

    private static Transform checkedCopy(Transform transform) {
        Objects.requireNonNull(transform, "transform");
        if (!transform.transform().isFinite() || !transform.normal().isFinite()) {
            throw new IllegalArgumentException("Attachment transforms must be finite");
        }
        return transform.copy();
    }

    /**
     * Detaches this group from all its direct children and closes the group itself. The
     * children remain open and retain their last root pose.
     */
    @Override
    public void close() {
        if (isClosed()) return;
        for (Attachment attachment : new ArrayList<>(children.values())) attachment.close();
        super.close();
    }

    /**
     * Root driver for one child in a transform group. Keep the handle to edit the local offset
     * or release the root slot with {@link #close()}; the child remains owned by its caller.
     */
    public final class Attachment implements RootTransformDriver {
        private final String anchorName;
        private final ModelInstance child;
        // Re-evaluate relative to the child's origin, rather than round a world-space float.
        private final AnchorModule.Attachment callback = ignored -> apply();
        private Transform offset;
        private boolean closed;

        private Attachment(String anchorName, ModelInstance child, Transform offset) {
            this.anchorName = anchorName;
            this.child = child;
            this.offset = offset;
        }

        /**
         * Identifies the original group, including after detachment.
         *
         * @return the parent group
         */
        public DummyModelInstance parent() { return DummyModelInstance.this; }

        /**
         * Identifies the child independently of its current root owner.
         *
         * @return the child this handle drives while attached
         */
        @Override public ModelInstance owner() { return child; }

        /**
         * Reports whether this handle has stopped driving the child.
         *
         * @return {@code true} after the attachment has detached
         */
        public boolean isClosed() { return closed; }

        /**
         * Replaces the child-root offset and requests a group pose update.
         *
         * @param localOffset new finite transform relative to the anchor, copied by the handle
         * @throws IllegalArgumentException if the offset is not finite
         * @throws NullPointerException if the offset is {@code null}
         * @throws IllegalStateException if the group or attachment is closed
         */
        public void setOffset(Transform localOffset) {
            parent().requireOpen();
            if (closed) throw new IllegalStateException("Attachment is closed");
            offset = checkedCopy(localOffset);
            parent().forceUpdate();
        }

        /**
         * Samples the parent and applies the anchor and offset to the child for this frame.
         * The frame sample is reused by children evaluated in the same prepared frame.
         *
         * @param partialTick frame interpolation fraction
         */
        @Override
        public void sampleRoot(float partialTick) {
            if (closed) return;
            // Also supports a child rendered by a manual host. Prepared automatic frames are
            // reused, so drawing several children does not resample the parent's animation.
            parent().prepareFrameSample(partialTick);
            parent().update();
            apply();
        }

        private void apply() {
            if (closed) return;
            if (child.isClosed()) { close(); return; }
            SkeletonInstance target = child.getSkeletonInstance();
            SkeletonInstance source = parent().getSkeletonInstance();
            if (source.isFloatingOriginEnabled() || target.isFloatingOriginEnabled()) {
                Vector3d origin = source.isFloatingOriginEnabled()
                        ? source.getWorldOrigin() : source.getWorldRootPosition();
                if (!target.isFloatingOriginEnabled()) target.enableFloatingOrigin(origin);
                else if (!target.getWorldOrigin().equals(origin, 0.0)) target.rebaseFloatingOrigin(origin);
            }
            Vector3d origin = target.isFloatingOriginEnabled() ? target.getWorldOrigin() : new Vector3d();
            Transform anchor = source.anchorTransformRelative(anchorName, origin);
            if (anchor != null) target.transformRoot(anchor.mul(offset));
        }

        /**
         * Releases the attachment's group registration when the child removes this root driver.
         * To detach through the handle, call {@link #close()}.
         *
         * @param instance model that removed the driver; only this attachment's child is handled
         */
        @Override
        public void detach(ModelInstance instance) {
            if (instance != child || closed) return;
            closed = true;
            children.remove(child, this);
            parent().detachFromAnchor(anchorName, callback);
        }

        /**
         * Releases this attachment and its root slot, leaving the child open at its most recently
         * applied root pose. Repeated calls leave it detached.
         */
        @Override
        public void close() {
            if (child.getRootTransformDriver() == this) child.setRootTransformDriver(null);
            else detach(child);
        }
    }
}
