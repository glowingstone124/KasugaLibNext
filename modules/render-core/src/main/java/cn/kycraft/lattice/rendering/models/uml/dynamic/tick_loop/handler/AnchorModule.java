package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler;

import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Publishes the world transform of every bound skeleton anchor after the
 * final pose (animation + IK + physics) of the tick is known.
 *
 * <p>Anchors are display sub-object attachment points authored on the
 * skeleton — e.g. a sword held in a player's hand. Hosts register an
 * {@link Attachment} per anchor name; each tick it receives the anchor's
 * current world transform (or {@code null} once the anchor or its bones no
 * longer resolve) and can place its attached object accordingly.</p>
 */
public class AnchorModule implements ModelTickLoopModule {
    private final Map<String, List<Attachment>> attachments = new LinkedHashMap<>();
    private final Map<Attachment, Transform> buffers = new IdentityHashMap<>();

    /** Receives an anchor's world transform on the thread evaluating the anchor stage. */
    @FunctionalInterface
    public interface Attachment {
        /**
         * Receives the sample for a single registration. Use {@link Transform#copy()} to retain
         * it beyond the callback: the same callback's buffer may be reused for another anchor
         * in the same pass.
         *
         * @param worldTransform borrowed world-space transform, or {@code null} while the anchor
         *                       has no usable evaluated pose
         */
        void accept(@Nullable Transform worldTransform);
    }

    /**
     * Registers the pair of an anchor name and a callback object. A repeated registration of
     * the same pair is idempotent; registrations of one callback on different names are separate.
     *
     * @param anchorName exact name to sample
     * @param attachment callback object to retain until detached
     * @throws NullPointerException if either argument is {@code null}
     */
    public void attach(String anchorName, Attachment attachment) {
        Objects.requireNonNull(anchorName, "anchorName");
        Objects.requireNonNull(attachment, "attachment");
        List<Attachment> list = attachments.computeIfAbsent(anchorName, ignored -> new ArrayList<>());
        if (list.stream().noneMatch(current -> current == attachment)) list.add(attachment);
        buffers.putIfAbsent(attachment, new Transform());
    }

    /**
     * Removes one registered pair by name and callback identity. This can also be called
     * from a callback; pairs that remain detached are skipped later in the current pass.
     *
     * @param anchorName name used to install the callback
     * @param attachment the same callback object
     * @return whether this registration existed and was removed
     */
    public boolean detach(String anchorName, Attachment attachment) {
        List<Attachment> list = attachments.get(anchorName);
        if (list == null) return false;
        boolean removed = list.removeIf(current -> current == attachment);
        if (list.isEmpty()) attachments.remove(anchorName);
        if (removed && attachments.values().stream().noneMatch(values -> values.stream().anyMatch(current -> current == attachment)))
            buffers.remove(attachment);
        return removed;
    }

    /** Clears the registered pairs and releases their reusable sample buffers. */
    public void detachAll() {
        attachments.clear();
        buffers.clear();
    }

    /**
     * Counts registered name and callback pairs.
     *
     * @return the total registrations across all names, including separate names for the same callback
     */
    public int attachmentCount() {
        return attachments.values().stream().mapToInt(List::size).sum();
    }

    /**
     * Delivers anchor samples from the loop's final evaluated pose to registered callbacks.
     * For unchanged registrations, visits names in insertion order and invokes the callbacks
     * for each name in their registration order.
     *
     * @param model model being evaluated
     * @param transforms pipeline input transforms; this stage reads the evaluated skeleton from the loop
     * @param loop owning model evaluation loop
     * @param deltaTime evaluation interval in seconds
     */
    @Override
    public void tick(Model model, PendingTransform[] transforms, ModelTickLoop loop, float deltaTime) {
        if (attachments.isEmpty()) return;
        var skeletonInstance = loop.getInstance().getSkeletonInstance();
        for (Map.Entry<String, List<Attachment>> entry : new ArrayList<>(attachments.entrySet())) {
            Transform world = skeletonInstance.anchorTransform(entry.getKey());
            for (Attachment attachment : new ArrayList<>(entry.getValue())) {
                if (!attachments.getOrDefault(entry.getKey(), List.of()).stream().anyMatch(current -> current == attachment)) continue;
                Transform buffer = buffers.get(attachment);
                if (world == null) {
                    attachment.accept(null);
                    continue;
                }
                buffer.set(world);
                attachment.accept(buffer);
            }
        }
    }

    /**
     * Releases all registrations when the owning model pipeline is destroyed.
     *
     * @param model model whose loop is shutting down
     */
    @Override
    public void destroy(Model model) {
        detachAll();
    }
}
