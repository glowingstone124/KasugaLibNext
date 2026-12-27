package cn.kycraft.lattice.uip.ldlib;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;

import static org.junit.jupiter.api.Assertions.*;

class SharedTreeTest {
    private final SharedTree tree = new SharedTree();

    private CompoundTag node(int id, String text, int... children) {
        var tag = new CompoundTag();
        tag.putInt("id", id);
        tag.putString("value", text);
        tag.putIntArray("children", children);
        return tag;
    }

    @Test void singleValueDeltaAndLateJoinUseSameRevision() {
        var state = new LinkedHashMap<Integer, CompoundTag>();
        state.put(1, node(1, "", 2, 3));
        state.put(2, node(2, "A"));
        state.put(3, node(3, "B"));
        tree.publish(state, 0);
        assertNull(tree.publish(new LinkedHashMap<>(state), 0));
        var changed = new LinkedHashMap<>(state);
        changed.put(3, node(3, "C"));
        var patch = tree.publish(changed, 0);
        assertEquals(1, patch.getLong("base"));
        assertEquals(2, patch.getLong("revision"));
        assertEquals(1, patch.getList("nodes", Tag.TAG_COMPOUND).size());
        assertEquals(changed.get(3), patch.getList("nodes", Tag.TAG_COMPOUND).getCompound(0));
        var snapshot = tree.snapshot();
        assertEquals(2, snapshot.getLong("revision"));
        assertEquals(3, snapshot.getList("nodes", Tag.TAG_COMPOUND).size());
        assertEquals(changed.get(3), snapshot.getList("nodes", Tag.TAG_COMPOUND).getCompound(2));
    }

    @Test void orderingModalAndRemovalAreIndependentOfValues() {
        var a = node(2, "same");
        var b = node(3, "same");
        tree.publish(Map.of(1, node(1, "", 2, 3), 2, a, 3, b), 0);
        var sorted = Map.of(1, node(1, "", 3, 2), 2, a, 3, b);
        assertEquals(1, tree.publish(sorted, 0).getList("nodes", Tag.TAG_COMPOUND).size());
        var modal = tree.publish(sorted, 3);
        assertEquals(3, modal.getInt("modal"));
        assertTrue(modal.getList("nodes", Tag.TAG_COMPOUND).isEmpty());
        var removal = tree.publish(Map.of(1, node(1, "", 2), 2, a), 0);
        assertArrayEquals(new int[]{3}, removal.getIntArray("removed"));
        assertFalse(tree.contains(3));
        assertEquals(0, tree.snapshot().getInt("modal"));
    }

    @Test void internalButtonCaptionKeepsItsSlotWhileApplicationChildrenMove() {
        var button = new Button().setText("One", false);
        var a = new Label();
        var b = new Label();
        button.addChild(a);
        button.addChild(b);
        int slot = button.getChildren().indexOf(button.text);
        assertTrue(slot >= 0);
        SharedTree.reorder(button, List.of(b, a));
        assertEquals(List.of(b, a), SharedTree.children(button));
        assertSame(button.text, button.getChildren().get(slot));
        assertThrows(IllegalArgumentException.class, () -> SharedTree.reorder(button, List.of(a)));
    }

    @Test void serverValuesMatchTheEditCodecLimit() {
        var field = new TextField();
        String limit = "车".repeat(SharedWire.MAX_TEXT);
        field.setValue(limit, false);
        assertEquals(limit, SharedTree.encode(field, ignored -> 1, null).getString("value"));
        field.setValue(limit + "次", false);
        assertThrows(IllegalArgumentException.class, () -> SharedTree.encode(field, ignored -> 1, null));
    }
}
