package cn.kycraft.lattice.uip.ldlib;

import cn.kycraft.lattice.core.ui.SharedAttachment;
import com.lowdragmc.lowdraglib2.gui.factory.IContainerUIHolder;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One transport per viewer. The menu lifecycle never ticks or destroys the shared application. */
final class SharedMenu extends ModularUIContainerMenu {
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, LdLibUiProvider.MOD_ID);
    static final Supplier<MenuType<ModularUIContainerMenu>> TYPE = MENUS.register("shared",
            () -> IMenuTypeExtension.create((id, inv, buf) ->
                    new SharedMenu(id, inv, buf.readUUID(), buf.readResourceLocation(), null, null)));

    final UUID view;
    final SharedModularUI owner;
    Consumer<CompoundTag> receive = ignored -> {};
    boolean ready;
    final List<CompoundTag> results = new ArrayList<>();
    final Set<Integer> rejectedEdits = new HashSet<>();
    final SharedAttachment attachment;
    boolean needsSnapshot;
    long lastPointer = -1;
    int pointer;
    int position;

    static void register(IEventBus bus) {
        MENUS.register(bus);
        bus.addListener(SharedWire::register);
    }

    SharedMenu(int id, Inventory inventory, UUID view, ResourceLocation sheet, SharedModularUI owner, SharedAttachment attachment) {
        super(TYPE.get(), id, inventory, new Host(sheet, owner));
        this.view = view;
        this.owner = owner;
        this.attachment = attachment;
    }

    private record Host(ResourceLocation sheet, SharedModularUI owner) implements IContainerUIHolder {
        @Override public ModularUI createUI(Player player) {
            var host = new UIElement().addClass("shared-host");
            if (!player.level().isClientSide) return ModularUI.of(UI.of(host), player);
            host.layout(l -> l.widthPercent(100).heightPercent(100));
            return ModularUI.of(sheet.equals(StylesheetManager.MODERN)
                    ? UI.of(host, sheet) : UI.of(host, StylesheetManager.MODERN, sheet), player);
        }

        @Override public boolean isStillValid(Player player) {
            return owner == null || owner.valid((ServerPlayer) player);
        }
    }

    boolean matches(int id, UUID attachment) {
        return id == containerId && view.equals(attachment);
    }

    ServerPlayer actor() {
        return (ServerPlayer) inventory.player;
    }

    void send(CompoundTag body) {
        if (actor().containerMenu == this && stillValid(actor())) {
            PacketDistributor.sendToPlayer(actor(), new SharedWire.Frame(containerId, view, body));
        }
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if (owner == null || !stillValid(actor())) return;
        try {
            if (needsSnapshot) {
                needsSnapshot = false;
                owner.snapshot(this);
            } else if (ready) owner.flush(actor());
        } catch (IllegalArgumentException | java.io.UncheckedIOException failure) {
            com.mojang.logging.LogUtils.getLogger().error("Cannot send shared screen", failure);
            actor().sendSystemMessage(net.minecraft.network.chat.Component.literal("Shared screen transfer failed"));
            owner.close();
        }
    }

    @Override public void removed(Player player) {
        if (owner != null) owner.detach(this);
        receive = ignored -> {};
        super.removed(player);
    }
}
