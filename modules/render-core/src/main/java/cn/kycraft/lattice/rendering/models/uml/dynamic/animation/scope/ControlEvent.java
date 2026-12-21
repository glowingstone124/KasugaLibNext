package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * An immutable event proposed in a controller's {@link ControlFrame}.
 *
 * <p>Choose a type ID understood by the receiving scope's
 * {@linkplain ManagedAnimationScope.Builder#controlEventSink(java.util.function.Consumer) event receiver}.
 * A managed scope forwards these events after publishing the committed step and its target batch.
 * Repeated instances of the same type are delivered as separate events.
 *
 * @param typeId the non-blank semantic type ID, stored verbatim
 */
public record ControlEvent(String typeId) {

    /**
     * Creates an event of the supplied semantic type.
     *
     * @param typeId non-null, non-blank identifier understood by the receiving scope
     * @throws IllegalArgumentException if the type ID is blank
     */
    public ControlEvent {
        Objects.requireNonNull(typeId, "typeId");
        if (typeId.isBlank()) {
            throw new IllegalArgumentException("control event typeId must not be blank");
        }
    }
}
