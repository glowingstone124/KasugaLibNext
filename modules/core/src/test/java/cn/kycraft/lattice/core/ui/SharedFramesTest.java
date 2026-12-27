package cn.kycraft.lattice.core.ui;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SharedFramesTest {
    private static CompoundTag payload() {
        byte[] bytes = new byte[145000];
        new Random(11).nextBytes(bytes);
        var tag = new CompoundTag();
        tag.putByteArray("data", bytes);
        tag.putString("caption", "机车运行监控");
        return tag;
    }

    private static List<CompoundTag> send(SharedFrames.Frame frame) {
        var parts = new ArrayList<CompoundTag>();
        frame.send(parts::add);
        return parts;
    }

    @Test void smallMessagesPassAndLargeMessagesApplyOnce() throws IOException {
        var receiver = new SharedFrames.Receiver();
        var small = new CompoundTag();
        small.putString("test", "abc");
        assertEquals(small, receiver.accept(send(SharedFrames.encode(small)).getFirst()));
        var data = payload();
        var prepared = SharedFrames.encode(data);
        var first = send(prepared);
        assertNotEquals(first.getFirst().getUUID("LatticeFrame"), send(prepared).getFirst().getUUID("LatticeFrame"));
        assertTrue(first.size() > 4);
        for (var part : first) {
            assertTrue(part.getByteArray("Bytes").length <= SharedFrames.PART);
            var restored = receiver.accept(part);
            if (part == first.getLast()) assertEquals(data, restored);
            else assertNull(restored);
        }
    }

    @Test void gapDiscardsTailAndRetryStartsFresh() throws IOException {
        var receiver = new SharedFrames.Receiver();
        var frame = SharedFrames.encode(payload());
        var parts = send(frame);
        assertNull(receiver.accept(parts.getFirst()));
        assertThrows(IOException.class, () -> receiver.accept(parts.get(2)));
        for (int i = 3; i < parts.size(); i++) assertNull(receiver.accept(parts.get(i)));
        var retry = send(frame);
        assertNull(receiver.accept(retry.getFirst()));
        assertThrows(IOException.class, () -> receiver.accept(send(frame).get(1)));
        CompoundTag result = null;
        for (var part : send(frame)) result = receiver.accept(part);
        assertEquals(payload(), result);
    }

    @Test void enforceBothBudgetsAndPartBoundaries() {
        var parts = send(SharedFrames.encode(payload()));
        var tiny = new SharedFrames.Receiver(2000, 2000);
        assertThrows(IOException.class, () -> tiny.accept(parts.getFirst()));
        var decoded = new SharedFrames.Receiver(200000, 2000);
        assertThrows(IOException.class, () -> {
            for (var p : parts) decoded.accept(p);
        });
        var invalid = parts.getFirst().copy();
        invalid.putByteArray("Bytes", new byte[4]);
        assertThrows(IOException.class, () -> new SharedFrames.Receiver().accept(invalid));
        assertThrows(IllegalArgumentException.class, () -> SharedFrames.encode(parts.getFirst()));
    }

    @Test void keysAreOpaqueAndOldAttachmentsCannotReplay() {
        var first = new SharedAttachment();
        var other = new SharedAttachment();
        assertTrue(first.consume(first.id(), 1));
        assertTrue(other.consume(other.id(), 1));
        assertFalse(first.consume(first.id(), 1));
        assertFalse(first.consume(other.id(), 2));
        assertTrue(first.consume(first.id(), 99));
        assertTrue(first.consume(first.id(), 2));
    }

    @Test void modifiedUtfLimitsApplyToNestedValuesAndKeys() throws IOException {
        var data = new CompoundTag();
        var list = new net.minecraft.nbt.ListTag();
        var inner = new CompoundTag();
        list.add(inner);
        data.put("labels", list);
        var oversized = "车".repeat(22000);
        inner.putString("text", oversized);
        assertThrows(IllegalArgumentException.class, () -> SharedFrames.encode(data));
        inner.remove("text");
        inner.putInt(oversized, 1);
        assertThrows(IllegalArgumentException.class, () -> SharedFrames.encode(data));
        inner.remove(oversized);
        inner.putString("text", "车".repeat(21845));
        var receiver = new SharedFrames.Receiver();
        CompoundTag result = null;
        for (var part : send(SharedFrames.encode(data))) result = receiver.accept(part);
        assertEquals(data, result);
    }

    @Test void senderUsesTheActualReaderBudgetForMultibyteLabels() throws IOException {
        var data = new CompoundTag();
        var labels = new net.minecraft.nbt.ListTag();
        var value = net.minecraft.nbt.StringTag.valueOf("车".repeat(4000));
        for (int i = 0; i < 5700; i++) labels.add(value);
        data.put("labels", labels);
        assertThrows(IllegalArgumentException.class, () -> SharedFrames.encode(data));
        labels.clear();
        labels.add(value);
        data.putString("车次", "A\0😀");
        data.putIntArray("ids", new int[]{1,2,3});
        data.put("nested", payload());
        var bytes = new java.io.ByteArrayOutputStream();
        net.minecraft.nbt.NbtIo.writeCompressed(data, bytes);
        var budget = net.minecraft.nbt.NbtAccounter.unlimitedHeap();
        net.minecraft.nbt.NbtIo.readCompressed(new java.io.ByteArrayInputStream(bytes.toByteArray()), budget);
        assertEquals(budget.getUsage(), SharedFrames.accountedSize(data, budget.getUsage()));
        assertThrows(IllegalArgumentException.class, () -> SharedFrames.accountedSize(data, budget.getUsage()-1));
    }
}
