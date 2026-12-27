package cn.kycraft.lattice.uip.ldlib;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** Presence is an overlay. Rendering it never moves the LDLib mouse or fires a widget event. */
final class SharedScreen extends ModularUIContainerScreen {
    final SharedMirror mirror;
    private int ticks;

    SharedScreen(ModularUIContainerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        mirror = new SharedMirror((SharedMenu) menu);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        // LDLib dispatches mouse-down to the last rendered hover. Re-hit-test a fast move + press.
        getMenu().modularUI.refreshHoveredElementAtScreen((float) x, (float) y);
        return super.mouseClicked(x, y, button);
    }

    @Override protected void containerTick() {
        super.containerTick();
        mirror.tickFrames();
        if (++ticks % 50 == 0) mirror.renew();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        mirror.point(mouseX, mouseY, Util.getMillis());
        for (int id : mirror.editors) {
            var field = mirror.widgets.get(id);
            var state = mirror.states.get(id);
            int x = Math.round(field.getPositionX() + field.getSizeWidth());
            int y = Math.round(field.getPositionY());
            if (!mirror.visibleAt(field, x - 2, y + 2)) continue;
            String name = state.getString("editorName");
            graphics.drawString(font, name, x - font.width(name), y - 8, 0xffffd875);
        }
        for (var presence : mirror.pointers.values()) {
            var target = mirror.widgets.get(presence.getInt("node"));
            if (target == null || !target.isVisible() || !target.isDisplayed()) continue;
            int pos = presence.getInt("pos");
            int x = Math.round(target.getPositionX() + target.getSizeWidth() * (pos >>> 16) / 65535f);
            int y = Math.round(target.getPositionY() + target.getSizeHeight() * (pos & 65535) / 65535f);
            if (!mirror.visibleAt(target, x, y)) continue;
            graphics.fill(x, y, x + 5, y + 2, 0xff55ffff);
            graphics.fill(x, y, x + 2, y + 5, 0xff55ffff);
            graphics.drawString(font, presence.getString("name"), x + 5, y + 4, 0xff55ffff);
        }
    }
}
