package cn.kycraft.lattice.core.ui;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

class SharedFieldsTest {
    @Test void disjointEditsFromTheSameFrameAreMerged() {
        var fields = new SharedFields();
        var base = fields.snapshot();
        var a = base.copy();
        a.putString("selection", "S1");
        var b = base.copy();
        b.putInt("page", 4);
        assertTrue(fields.apply(SharedFields.changes(base, a)));
        assertTrue(fields.apply(SharedFields.changes(base, b)));
        assertEquals(2, fields.revision());
        assertEquals("S1", fields.snapshot().getString("selection"));
        assertEquals(4, fields.snapshot().getInt("page"));
        assertTrue(fields.apply(b));
        assertEquals(2, fields.revision());
        assertTrue(new SharedFields().snapshot().isEmpty());
    }

    @Test void compactTablesAreIsolatedAndUseTheSameBudgetAsOtherFields() {
        var fields = new SharedFields();
        var patch = new CompoundTag();
        patch.putIntArray("visits", new int[]{1, 2, 3});
        assertTrue(fields.apply(patch));
        patch.getIntArray("visits")[0] = 99;
        fields.snapshot().getIntArray("visits")[0] = 42;
        assertArrayEquals(new int[]{1, 2, 3}, fields.snapshot().getIntArray("visits"));
        patch.putIntArray("calendar", new int[32768]);
        assertFalse(fields.apply(patch));
        assertEquals(1, fields.revision());
        assertFalse(fields.snapshot().contains("calendar"));
    }

    @Test void rejectsInvalidFieldsAtomicallyAndCopiesMutableValues() {
        var fields = new SharedFields();
        var change = new CompoundTag();
        var list = new ListTag();
        list.add(StringTag.valueOf("one"));
        change.put("selected", list);
        assertTrue(fields.apply(change));
        list.clear();
        assertFalse(fields.snapshot().getList("selected", 8).isEmpty());
        list.add(StringTag.valueOf("x".repeat(2049)));
        assertFalse(fields.apply(change));
        list.clear();
        change.putDouble("scale", Double.NaN);
        assertFalse(fields.apply(change));
        change.put("scale", new CompoundTag());
        assertFalse(fields.apply(change));
        assertEquals(1, fields.revision());
        assertFalse(fields.snapshot().getList("selected", 8).isEmpty());
    }
}
