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

    @Test void completeMemoFitsAndAnInvalidUpdateCannotPoisonTheNextSnapshot() {
        var fields = new SharedFields(4096);
        var memo = new CompoundTag();
        memo.putString("body", "记".repeat(3000));
        assertFalse(new SharedFields().apply(memo));
        assertTrue(fields.apply(memo));
        var invalid = new CompoundTag();
        invalid.putString("body", "字".repeat(4097));
        assertFalse(fields.apply(invalid));
        invalid.putString("body", "new");
        invalid.putInt("LatticeFrame", 1);
        assertFalse(fields.apply(invalid));
        assertEquals(memo, fields.snapshot());
        assertEquals(1, fields.revision());
        assertDoesNotThrow(() -> { SharedFrames.encode(fields.snapshot()); });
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

    @Test void multibytePatchesMustFitTogetherInTheReceiverBudget() {
        var fields = new SharedFields();
        var first = new CompoundTag();
        var second = new CompoundTag();
        for (int i = 0; i < 24; i++)
            (i < 12 ? first : second).putString("name" + i, "车".repeat(2000));
        assertTrue(fields.apply(first));
        assertTrue(new SharedFields().apply(second));
        assertFalse(fields.apply(second));
        assertEquals(1, fields.revision());
        assertEquals(first, fields.snapshot());
        assertTrue(SharedFrames.accountedSize(fields.snapshot(), 131072) <= 131072);
    }
}
