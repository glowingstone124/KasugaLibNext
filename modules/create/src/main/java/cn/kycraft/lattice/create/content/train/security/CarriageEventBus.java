package cn.kycraft.lattice.create.content.train.security;

import cn.kycraft.lattice.create.content.train.device.ITrainDeviceRegistration;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;

import com.mojang.logging.LogUtils;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;

import java.util.*;
import java.util.function.Consumer;

/**
 * Server-thread device bus for one stable carriage. Attach a port to queue events and subscribe
 * during the train's update phases. Retained event types replay their latest delivered values to
 * new subscribers on the next dispatch.
 */
public final class CarriageEventBus {
    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * Describes the payload and retention policy of a carriage event.
     *
     * @param id event identifier
     * @param payloadClass runtime class used to check payloads
     * @param retained whether to retain the latest delivered value per source for replay
     * @param <T> payload type
     */
    public record Type<T>(ResourceLocation id, Class<T> payloadClass, boolean retained) {
        /**
         * Creates a descriptor with an identifier, runtime payload type and replay policy.
         *
         * @throws NullPointerException if the identifier or payload class is null
         * @param id event identifier
         * @param payloadClass runtime class used to check payloads
         * @param retained whether to retain the latest delivered value per source for replay
         */
        public Type {
            Objects.requireNonNull(id);
            Objects.requireNonNull(payloadClass);
        }
    }

    /**
     * A delivered event with its carriage, source and timing.
     *
     * @param carriageId stable carriage identity
     * @param sourceId identifier of the emitting device
     * @param occurredTick tick supplied by the emitter
     * @param receivedTick tick of this dispatch, including when replaying a retained event
     * @param sequence sequence number assigned by the emitting port
     * @param payload value supplied by the emitter
     * @param <T> payload type
     */
    public record Message<T>(
            UUID carriageId,
            UUID sourceId,
            long occurredTick,
            long receivedTick,
            long sequence,
            T payload) {}

    private record Key(Type<?> type, UUID source) {}

    private record Pending(
            Port source, Type<?> type, Object value, long tick, long sequence, long generation) {}

    private final class Listener<T> implements AutoCloseable {
        final Port owner;
        final Type<T> type;
        final UUID source;
        final Consumer<Message<T>> callback;
        boolean closed;

        Listener(Port owner, Type<T> type, UUID source, Consumer<Message<T>> callback) {
            this.owner = owner;
            this.type = type;
            this.source = source;
            this.callback = callback;
        }

        void deliver(Pending p, long tick) {
            if (!closed
                    && owner.active
                    && p.type.equals(type)
                    && (source == null || source.equals(p.source.id)))
                callback.accept(
                        new Message<>(
                                carriageId,
                                p.source.id,
                                p.tick,
                                tick,
                                p.sequence,
                                type.payloadClass.cast(p.value)));
        }

        public void close() {
            closed = true;
            listeners.remove(this);
        }
    }

    private record Replay(Listener<?> listener, Pending state) {}

    private final UUID carriageId;
    private final Map<UUID, Port> ports = new LinkedHashMap<>();
    private final Map<Key, Pending> latest = new LinkedHashMap<>();
    private final List<Listener<?>> listeners = new ArrayList<>();
    private final ArrayDeque<Pending> queue = new ArrayDeque<>();
    private final ArrayDeque<Replay> replays = new ArrayDeque<>();
    private boolean dispatching;

    /**
     * A payload may implement this interface to offer concise display text without changing the object
     * delivered to subscribers.
     */
    public interface Readout {
        /**
         * Produces the diagnostic text for this value.
         *
         * @return short human-readable readout
         */
        String readout();
    }

    /**
     * Describes one newly dispatched live publication. Scheduled delivery of a retained value is not a
     * second traffic event.
     *
     * @param type event type identifier
     * @param source emitting device UUID
     * @param occurred tick supplied by the emitter
     * @param delivered tick supplied to dispatch
     * @param sequence sequence assigned by the source port
     * @param payload the original published payload reference
     */
    public record Traffic(
            ResourceLocation type,
            UUID source,
            long occurred,
            long delivered,
            long sequence,
            Object payload) {}

    /**
     * Describes an attached diagnostic endpoint at the time the list was collected.
     *
     * @param id port's device UUID
     * @param position current carriage-local position
     * @param name display name supplied on attachment, empty if absent
     */
    public record Endpoint(UUID id, BlockPos position, String name) {}

    private final Set<Consumer<Traffic>> taps = new LinkedHashSet<>();

    /**
     * A diagnostic tap sees each dispatch once, even when there are zero or many subscribers.
     * Retained replays are deliveries, not new traffic. No history is held by the bus.
     * <p>Registers a diagnostic observer. A runtime exception detaches that observer; ordinary
     * subscriptions and retained replays are separate.
     *
     * @param tap callback for each live publication that reaches dispatch
     * @return action that removes this observer
     */
    public Runnable observe(Consumer<Traffic> tap) {
        taps.add(Objects.requireNonNull(tap));
        return () -> taps.remove(tap);
    }

    /**
     * Lists current ports in attachment order with their names and local block positions.
     *
     * @return unmodifiable endpoint snapshot
     */
    public List<Endpoint> endpoints() {
        return ports.values().stream()
                .map(p -> new Endpoint(p.id, p.location.position(), p.name))
                .toList();
    }

    private void trace(Pending p, long tick) {
        if (taps.isEmpty()) return;
        var event = new Traffic(p.type.id(), p.source.id, p.tick, tick, p.sequence, p.value);
        for (var tap : List.copyOf(taps)) {
            try {
                tap.accept(event);
            } catch (RuntimeException e) {
                taps.remove(tap);
                LOGGER.warn("Detached failing diagnostic listener on {}", carriageId, e);
            }
        }
    }

    /**
     * Creates an empty bus for a carriage.
     *
     * @param carriageId stable carriage identity used by all attached ports
     */
    public CarriageEventBus(UUID carriageId) {
        this.carriageId = Objects.requireNonNull(carriageId);
    }

    /**
     * Attaches a device and closes any previous port for the same ID on this bus.
     * <p>Supplies an empty display name for this attachment.
     *
     * @param location location on this physical carriage
     * @param id device identity
     * @return the newly attached port
     * @throws IllegalArgumentException if the location belongs to another carriage
     */
    public Port attach(TrainDeviceLocation location, UUID id) {
        return attach(location, id, "");
    }

    /**
     * Attaches a named port and closes any prior port with the same ID on this bus.
     *
     * @param location location on this physical carriage
     * @param id device identity
     * @param name diagnostic name, or null for an empty name
     * @return the newly attached port
     * @throws IllegalArgumentException if the location belongs to another carriage
     */
    public Port attach(TrainDeviceLocation location, UUID id, String name) {
        if (!carriageId.equals(location.carriageId()))
            throw new IllegalArgumentException("Wrong carriage");
        Port previous = ports.get(id);
        if (previous != null) previous.close();
        Port port = new Port(location, id, name);
        ports.put(id, port);
        return port;
    }

    /** Device attachment for publishing to and subscribing on this carriage's bus. */
    public final class Port implements ITrainDeviceRegistration.Connection {
        private TrainDeviceLocation location;
        private final UUID id;
        private long sequence;
        private long generation;
        private boolean active = true;

        private final String name;

        private Port(TrainDeviceLocation location, UUID id, String name) {
            this.name = Objects.requireNonNullElse(name, "");
            this.location = location;
            this.id = Objects.requireNonNull(id);
        }

        /**
         * Returns the routing metadata most recently assigned to this attachment.
         *
         * @return current location, updated by {@link #relocate(TrainDeviceLocation)}
         */
        public TrainDeviceLocation location() {
            return location;
        }

        /**
         * Returns the identity stamped on messages from this port.
         *
         * @return attachment's device ID within the carriage
         */
        public UUID deviceId() {
            return id;
        }

        /**
         * Checks whether this attachment can still publish or subscribe.
         *
         * @return true until the port is closed or replaced by another attachment with the same ID
         */
        public boolean active() {
            return active;
        }

        /**
         * Updates the device location while preserving the port and its subscriptions.
         *
         * @param next new location on the same stable carriage
         * @throws IllegalArgumentException if the location belongs to another carriage
         */
        public void relocate(TrainDeviceLocation next) {
            if (!carriageId.equals(next.carriageId()))
                throw new IllegalArgumentException("Wrong carriage");
            location = next;
        }

        /**
         * Queues a payload by reference. Pass an immutable value or a snapshot owned by the
         * event. Each accepted publication gets the next sequence number on this port, starting
         * at one; its occurrence tick is metadata, not a sort key.
         *
         * @param type carriage event descriptor
         * @param value non-null payload matching the descriptor's runtime class
         * @param occurredTick original server tick to carry in the message
         * @param <T> payload type
         * @throws IllegalStateException if the port has closed
         * @throws NullPointerException if the descriptor or value is null
         * @throws ClassCastException if a raw call supplies a value of the wrong runtime class
         */
        public <T> void emit(Type<T> type, T value, long occurredTick) {
            if (!active) throw new IllegalStateException("Device disconnected");
            Objects.requireNonNull(type.payloadClass.cast(value));
            queue.add(new Pending(this, type, value, occurredTick, ++sequence, generation));
        }

        /**
         * Subscribes to an event, optionally from one device. Retained values are queued for replay
         * during the next dispatch.
         *
         * @param type event type
         * @param source device ID filter, or {@code null} for all devices on this carriage
         * @param callback server-thread callback, called during dispatch
         * @param <T> payload type
         * @return a subscription to close to unsubscribe early; closing the port also unsubscribes it
         * @throws IllegalStateException if this port has been disconnected
         */
        public <T> AutoCloseable subscribe(
                Type<T> type, UUID source, Consumer<Message<T>> callback) {
            if (!active) throw new IllegalStateException("Device disconnected");
            Listener<T> listener =
                    new Listener<>(this, type, source, Objects.requireNonNull(callback));
            listeners.add(listener);
            if (type.retained)
                for (Pending p : latest.values())
                    if (p.type.equals(type) && (source == null || source.equals(p.source.id)))
                        replays.add(new Replay(listener, p));
            return listener;
        }

        /**
         * Subscribes to an event from any device attached to this carriage.
         *
         * @param type event type
         * @param callback server-thread callback, called during dispatch
         * @param <T> payload type
         * @return a subscription owned by this port
         * @throws IllegalStateException if this port has been disconnected
         */
        public <T> AutoCloseable subscribe(Type<T> type, Consumer<Message<T>> callback) {
            return subscribe(type, null, callback);
        }

        /** Discards queued publications, retained samples and scheduled replays from this port. */
        public void invalidate() {
            generation++;
            queue.removeIf(p -> p.source == this);
            latest.values().removeIf(state -> state.source == this);
            replays.removeIf(r -> r.state.source == this);
        }

        /**
         * Removes this source's waiting publications, retained value and waiting replays for one
         * type. Unlike {@link #invalidate()}, it does not change the source generation checked by
         * an already-started dispatch batch.
         *
         * @param type event type to discard
         * @throws NullPointerException if the event type is null
         */
        public void discardQueued(Type<?> type) {
            Objects.requireNonNull(type);
            queue.removeIf(p -> p.source == this && p.type.equals(type));
            latest.computeIfPresent(new Key(type, id), (key, state) -> state.source == this ? null : state);
            replays.removeIf(r -> r.state.source == this && r.state.type.equals(type));
        }

        /** Detaches the port, drops its pending and retained events and closes its subscriptions. */
        @Override
        public void close() {
            if (!active) return;
            active = false;
            invalidate();
            ports.remove(id, this);
            for (var listener : List.copyOf(listeners))
                if (listener.owner == this) listener.close();
        }
    }

    /**
     * Delivers scheduled replays and then queued events. Events emitted by callbacks are queued for
     * the next dispatch.
     * <p>Takes a snapshot of pending work, handles retained replays before live events, and calls
     * diagnostic taps only for live publications. Events queued by callbacks wait for the next
     * non-recursive call.
     *
     * @param tick receipt tick applied to these deliveries
     * @throws IllegalStateException if called recursively
     */
    public void dispatch(long tick) {
        if (dispatching) throw new IllegalStateException("Recursive dispatch");
        dispatching = true;
        try {
            var replayBatch = new ArrayList<>(replays);
            replays.clear();
            var batch = new ArrayList<>(queue);
            queue.clear();
            for (var r : replayBatch)
                if (r.state.source.active && r.state.generation == r.state.source.generation)
                    safeDeliver(r.listener, r.state, tick, true);
            for (Pending p : batch) {
                if (!p.source.active || p.generation != p.source.generation) continue;
                trace(p, tick);
                if (p.type.retained) latest.put(new Key(p.type, p.source.id), p);
                for (var listener : List.copyOf(listeners)) {
                    if (!p.source.active || p.generation != p.source.generation) break;
                    safeDeliver(listener, p, tick, false);
                }
            }
        } finally {
            dispatching = false;
        }
    }

    private void safeDeliver(Listener<?> listener, Pending pending, long tick, boolean replay) {
        try {
            listener.deliver(pending, tick);
        } catch (Exception e) {
            LOGGER.warn(
                    "Carriage {} event bus {} delivery failed on subscriber {} for event {} from"
                        + " {}",
                    carriageId,
                    replay ? "replay" : "live",
                    listener.owner.id,
                    pending.type.id(),
                    pending.source.id,
                    e);
        }
    }

    /**
     * Drops waiting publications and waiting replays for this carriage. Ports, subscriptions
     * and previously delivered retained values remain in place; ownership transfer uses this
     * to discard pending actions before the next dispatch.
     */
    public void discardPending() {
        queue.clear();
        replays.clear();
    }
}
