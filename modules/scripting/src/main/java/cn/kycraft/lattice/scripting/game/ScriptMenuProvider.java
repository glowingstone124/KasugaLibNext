package cn.kycraft.lattice.scripting.game;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Menu implementation with a matching client-side screen. */
public interface ScriptMenuProvider {
    /**
     * Returns whether this provider can open a menu for a player.
     *
     * @param player the player who would open the menu
     * @return whether the provider is available for the player
     */
    boolean supports(ServerPlayer player);

    /**
     * Returns whether the provider supports Compose-backed menu content.
     *
     * @return whether Compose content is available
     */
    default boolean compositionAvailable() { return false; }

    /**
     * Returns whether this provider supports the selected menu definition for a player.
     *
     * @param player the player who would open the menu
     * @param definition the menu definition
     * @return whether the provider supports the definition
     */
    default boolean supports(ServerPlayer player, ScriptMenuDefinition definition) { return supports(player); }

    /**
     * Opens a menu and installs action handling.
     *
     * @param player the player opening the menu
     * @param definition the menu definition
     * @param storage optional menu storage
     * @param valid checks whether the menu is still valid
     * @param action receives action events
     * @return the opened container ID, or zero when opening failed
     */
    int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
             BooleanSupplier valid, BiConsumer<Integer, String> action);

    /**
     * Opens a menu with progress-value access.
     *
     * @param player the player opening the menu
     * @param definition the menu definition
     * @param storage optional menu storage
     * @param valid checks whether the menu is still valid
     * @param action receives action events
     * @param progress reads progress values by ID
     * @return the opened container ID, or zero when opening failed
     */
    default int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                     BooleanSupplier valid, BiConsumer<Integer, String> action, Function<String, Float> progress) {
        return open(player, definition, storage, valid, action);
    }

    /**
     * Opens a menu with progress-value and input handling.
     *
     * @param player the player opening the menu
     * @param definition the menu definition
     * @param storage optional menu storage
     * @param valid checks whether the menu is still valid
     * @param action receives action events
     * @param progress reads progress values by ID
     * @param input receives control input events
     * @return the opened container ID, or zero when opening failed
     */
    default int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                     BooleanSupplier valid, BiConsumer<Integer, String> action, Function<String, Float> progress,
                     BiConsumer<Integer, ScriptMenuDefinition.ControlInput> input) {
        return open(player, definition, storage, valid, action, progress);
    }
}
