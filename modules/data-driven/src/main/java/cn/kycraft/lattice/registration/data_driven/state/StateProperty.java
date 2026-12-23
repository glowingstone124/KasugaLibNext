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

/**
 * A typed reference to one actual block-state property of a particular block.
 *
 * @param <T> comparable property value type
 */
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
     * Resolves the actual property instance. JSON-created properties are not global constants.
     *
     * @param block block owning the property
     * @param name property name
     * @param valueType expected property value type
     * @param <T> comparable property value type
     * @return typed state-property reference
     * @throws IllegalArgumentException when the property is absent or has another value type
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
     * Returns the block owning this property.
     *
     * @return owning block
     */
    public Block block() { return block; }

    /**
     * Returns the actual Minecraft property instance.
     *
     * @return Minecraft property
     */
    public Property<T> property() { return property; }

    /**
     * Returns this property's value from a compatible block state.
     *
     * @param state compatible block state
     * @return property value
     */
    public T get(BlockState state) {
        requireBlock(state);
        return state.getValue(property);
    }

    /**
     * Returns this property's value at a world position.
     *
     * @param level block reader
     * @param pos block position
     * @return property value
     */
    public T get(BlockGetter level, BlockPos pos) {
        return get(level.getBlockState(pos));
    }

    /**
     * Returns another immutable state. This does not change the world or fire listeners.
     *
     * @param state compatible source state
     * @param value new property value
     * @return updated immutable block state
     */
    public BlockState with(BlockState state, T value) {
        requireBlock(state);
        return state.setValue(property, Objects.requireNonNull(value, "value"));
    }

    /**
     * Changes the server world, notifying neighbours and clients using Minecraft's flags 3.
     *
     * @param level server level to modify
     * @param pos block position
     * @param value new property value
     * @return whether the world accepted a changed state
     */
    public boolean set(ServerLevel level, BlockPos pos, T value) {
        return set(level, pos, value, Block.UPDATE_ALL);
    }

    /**
     * Changes the server world with explicit Minecraft update flags.
     *
     * @param level server level to modify
     * @param pos block position
     * @param value new property value
     * @param flags Minecraft block-update flags
     * @return whether the world accepted a changed state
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
     * Listens on the logical server until the returned subscription is closed.
     *
     * @param callback synchronous read-only state-change callback
     * @return subscription that removes the callback when closed
     */
    public Subscription onChange(Consumer<Change<T>> callback) {
        return onChange(Side.SERVER, callback);
    }

    /**
     * Listens on the selected logical side.
     *
     * @param side side receiving callbacks
     * @param callback synchronous read-only state-change callback
     * @return subscription that removes the callback when closed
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
     * Forwards a NeoForge block callback to registered property listeners.
     *
     * @param reader level reader receiving the callback
     * @param pos changed block position
     * @param oldState state before the change
     * @param newState state after the change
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

    /** Logical side on which a property listener receives callbacks. */
    public enum Side {
        /** Server-side callbacks. */
        SERVER,
        /** Client-side callbacks. */
        CLIENT,
        /** Callbacks on both logical sides. */
        BOTH;

        private boolean matches(boolean clientSide) {
            return this == BOTH || (clientSide ? this == CLIENT : this == SERVER);
        }
    }

    /**
     * An immutable observation. Its level is read-only during the synchronous callback.
     *
     * @param <T> comparable property value type
     * @param level level containing the changed block
     * @param pos immutable block position
     * @param oldState state before the change
     * @param newState state after the change
     * @param oldValue property value before the change
     * @param newValue property value after the change
     */
    public record Change<T extends Comparable<T>>(LevelReader level, BlockPos pos,
            BlockState oldState, BlockState newState, T oldValue, T newValue) {}

    /** Closing a subscription is idempotent. The owner is responsible for its lifecycle. */
    @FunctionalInterface
    public interface Subscription extends AutoCloseable {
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
