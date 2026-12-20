package cn.kycraft.lattice.registration.data_driven.state;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.slf4j.Logger;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** A typed reference to one actual block-state property of a particular block. */
public final class StateProperty<T extends Comparable<T>> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ConcurrentMap<Key, CopyOnWriteArrayList<Listener<?>>> LISTENERS = new ConcurrentHashMap<>();
    private static final ThreadLocal<Integer> CALLBACK_DEPTH = new ThreadLocal<>();

    private final Block block;
    private final Property<T> property;

    private StateProperty(Block block, Property<T> property) {
        this.block = block;
        this.property = property;
    }

    /**
     * Resolves the property instance from the given block's state definition.
     *
     * @param <T> the exact property value type
     * @param block the block that declares the property
     * @param name the serialized property name
     * @param valueType the exact value class declared by the property
     * @return a typed reference to that property on that block
     * @throws IllegalArgumentException if the property is absent or its value class differs
     */
    @SuppressWarnings("unchecked")
    public static <T extends Comparable<T>> StateProperty<T> of(Block block, String name, Class<T> valueType) {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(valueType, "valueType");
        Property<?> property = block.getStateDefinition().getProperty(name);
        if (property == null) {
            throw new IllegalArgumentException("Block " + block + " has no state property '" + name + "'");
        }
        if (property.getValueClass() != valueType) {
            throw new IllegalArgumentException("Property '" + name + "' has value type "
                    + property.getValueClass().getName() + ", not " + valueType.getName());
        }
        return new StateProperty<>(block, (Property<T>) property);
    }

    /**
     * @return the block that owns this property reference
     */
    public Block block() { return block; }

    /**
     * @return the exact Minecraft property from the block's state definition
     */
    public Property<T> property() { return property; }

    /**
     * Reads the value from the supplied state.
     *
     * @param state a state of the owning block
     * @return the property's current value
     * @throws IllegalArgumentException if the state belongs to a different block
     */
    public T get(BlockState state) {
        requireBlock(state);
        return state.getValue(property);
    }

    /**
     * Reads the value from the block state currently at a world position.
     *
     * @param level the block-state reader
     * @param pos the position to read
     * @return the property's current value
     * @throws IllegalArgumentException if the position contains a different block
     */
    public T get(BlockGetter level, BlockPos pos) {
        return get(level.getBlockState(pos));
    }

    /**
     * Selects a state with the requested value without updating the world.
     * An unchanged value returns the supplied state.
     *
     * @param state a state of the owning block
     * @param value an allowed value of the property
     * @return the immutable state with that value
     * @throws IllegalArgumentException if the state belongs to a different block or the value is not allowed
     */
    public BlockState with(BlockState state, T value) {
        requireBlock(state);
        return state.setValue(property, Objects.requireNonNull(value, "value"));
    }

    /**
     * Sets the value on the server thread and notifies neighbors and clients using
     * {@link Block#UPDATE_ALL}.
     *
     * @param level the server level
     * @param pos a position occupied by the owning block
     * @param value an allowed value of the property
     * @return whether Minecraft accepted an actual state change
     * @throws IllegalStateException if called off the server thread or from a property change callback
     * @throws IllegalArgumentException if the position contains a different block or the value is not allowed
     */
    public boolean set(ServerLevel level, BlockPos pos, T value) {
        return set(level, pos, value, Block.UPDATE_ALL);
    }

    /**
     * Sets the value on the server thread using the supplied Minecraft update flags.
     *
     * @param level the server level
     * @param pos a position occupied by the owning block
     * @param value an allowed value of the property
     * @param flags the flags passed to {@link Level#setBlock(BlockPos, BlockState, int)}
     * @return {@code true} when Minecraft accepts a changed state, or {@code false} for a no-op or rejected update
     * @throws IllegalStateException if called off the server thread or from a property change callback
     * @throws IllegalArgumentException if the position contains a different block or the value is not allowed
     */
    public boolean set(ServerLevel level, BlockPos pos, T value, int flags) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("Block-state writes must run on the server thread");
        }
        if (CALLBACK_DEPTH.get() != null) {
            throw new IllegalStateException("Cannot change the world from an onChange callback; defer the write");
        }
        BlockState previous = level.getBlockState(pos);
        BlockState next = with(previous, value);
        return next != previous && level.setBlock(pos, next, flags);
    }

    /**
     * Subscribes to changes on the logical server.
     *
     * @param callback the synchronous observer; defer world writes until after it returns
     * @return the subscription to close when observation is no longer needed
     */
    public Subscription onChange(Consumer<Change<T>> callback) {
        return onChange(Side.SERVER, callback);
    }

    /**
     * Subscribes to value changes on the selected logical side across positions of the owning block.
     * The block's NeoForge state-change hook dispatches observers synchronously. Read the level
     * during the callback and defer writes until after it returns. A callback's runtime exception
     * is logged and dispatch continues to the remaining observers.
     *
     * @param side the logical side or sides that dispatch changes
     * @param callback the observer for changed values
     * @return the subscription to close when observation is no longer needed
     */
    public Subscription onChange(Side side, Consumer<Change<T>> callback) {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(callback, "callback");
        Key key = new Key(block, property);
        Listener<T> listener = new Listener<>(side, callback);
        LISTENERS.compute(key, (ignored, existing) -> {
            CopyOnWriteArrayList<Listener<?>> result = existing == null ? new CopyOnWriteArrayList<>() : existing;
            result.add(listener);
            return result;
        });
        return () -> {
            if (!listener.active.compareAndSet(true, false)) return;
            LISTENERS.computeIfPresent(key, (ignored, existing) -> {
                existing.remove(listener);
                return existing.isEmpty() ? null : existing;
            });
        };
    }

    private void requireBlock(BlockState state) {
        Objects.requireNonNull(state, "state");
        if (!state.is(block)) {
            throw new IllegalArgumentException("Property '" + property.getName() + "' belongs to "
                    + block + ", not " + state.getBlock());
        }
    }

    /**
     * Dispatches same-block value changes from a NeoForge state-change hook.
     * Forward the hook once per update; {@link DataDrivenBlock} already forwards it.
     * Dispatch occurs for a live {@link Level} outside snapshot restoration, and only for
     * properties whose value actually changed.
     *
     * @param reader the level reporting the change
     * @param pos the changed position
     * @param oldState the previous state
     * @param newState the replacement state
     */
    public static void notifyChanges(LevelReader reader, BlockPos pos, BlockState oldState, BlockState newState) {
        if (LISTENERS.isEmpty() || oldState == newState || oldState.getBlock() != newState.getBlock()
                || !(reader instanceof Level level) || level.restoringBlockSnapshots) return;
        for (Property<?> property : newState.getProperties()) {
            CopyOnWriteArrayList<Listener<?>> listeners = LISTENERS.get(new Key(newState.getBlock(), property));
            if (listeners != null) notifyProperty(reader, level.isClientSide, pos, oldState, newState, property, listeners);
        }
    }

    private static <T extends Comparable<T>> void notifyProperty(LevelReader level, boolean clientSide, BlockPos pos,
            BlockState oldState, BlockState newState, Property<T> property, CopyOnWriteArrayList<Listener<?>> listeners) {
        if (!oldState.hasProperty(property)) return;
        T oldValue = oldState.getValue(property);
        T newValue = newState.getValue(property);
        if (oldValue.equals(newValue)) return;
        Change<T> change = new Change<>(level, pos.immutable(), oldState, newState, oldValue, newValue);
        for (Listener<?> raw : listeners) {
            @SuppressWarnings("unchecked") Listener<T> listener = (Listener<T>) raw;
            if (!listener.active.get() || !listener.side.matches(clientSide)) continue;
            Integer depth = CALLBACK_DEPTH.get();
            CALLBACK_DEPTH.set(depth == null ? 1 : depth + 1);
            try {
                listener.callback.accept(change);
            } catch (RuntimeException e) {
                LOGGER.error("Block-state listener for '{}' on {} failed at {}", property.getName(), newState.getBlock(), pos, e);
            } finally {
                if (depth == null) CALLBACK_DEPTH.remove();
                else CALLBACK_DEPTH.set(depth);
            }
        }
    }

    /** Logical sides on which a property observer receives updates. */
    public enum Side {
        /** The logical server. */
        SERVER,
        /** The logical client. */
        CLIENT,
        /** Either logical side. */
        BOTH;

        private boolean matches(boolean clientSide) {
            return this == BOTH || (clientSide ? this == CLIENT : this == SERVER);
        }
    }

    /**
     * An observation of a property transition, with an immutable position.
     *
     * @param <T> the property's value type
     * @param level the level to read during the callback
     * @param pos the changed position
     * @param oldState the state before the update
     * @param newState the state after the update
     * @param oldValue the property's previous value
     * @param newValue the property's replacement value
     */
    public record Change<T extends Comparable<T>>(LevelReader level, BlockPos pos,
            BlockState oldState, BlockState newState, T oldValue, T newValue) {}

    /** Closing a subscription is idempotent; the owner is responsible for its lifecycle. */
    @FunctionalInterface
    public interface Subscription extends AutoCloseable {
        /** Unsubscribes the observer; subsequent calls leave the subscription closed. */
        @Override void close();
    }

    private record Key(Block block, Property<?> property) {}

    private static final class Listener<T extends Comparable<T>> {
        private final Side side;
        private final Consumer<Change<T>> callback;
        private final AtomicBoolean active = new AtomicBoolean(true);

        private Listener(Side side, Consumer<Change<T>> callback) {
            this.side = side;
            this.callback = callback;
        }
    }
}
