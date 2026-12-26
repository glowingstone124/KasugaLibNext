package cn.kycraft.lattice.core.ui;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;

import java.util.Objects;

/**
 * Small, flat presentation fields for custom controls. Create one instance per application
 * on the server thread. Fields are untrusted display preferences, never business commands.
 * A patch only modifies its named fields. Concurrent changes to unrelated controls compose.
 */
public final class SharedFields {
    private CompoundTag values = new CompoundTag();
    private long revision;

    /** Current application-wide revision, advanced by each effective batch of changes. */
    public long revision() { return revision; }

    /** Independent full snapshot suitable for late subscribers. */
    public CompoundTag snapshot() { return values.copy(); }

    /** Extract changes to scalars, integer arrays and ordered string lists. Reset a field by writing its explicit default. */
    public static CompoundTag changes(CompoundTag previous, CompoundTag current) {
        var patch = new CompoundTag();
        for (String key : current.getAllKeys())
            if (!Objects.equals(previous.get(key), current.get(key))) patch.put(key, current.get(key).copy());
        return patch;
    }

    /**
     * Merge a bounded patch atomically. Returns false on malformed fields or size overflow.
     * Keys are limited to 80 characters, strings to 2048, the entire set to 128 KiB of accounted NBT.
     */
    public boolean apply(CompoundTag patch) {
        if (patch.size() > 256 || patch.sizeInBytes() > 131072) return false;
        for (String key : patch.getAllKeys()) {
            var value = patch.get(key);
            if (key.isEmpty() || key.length() > 80) return false;
            if (value instanceof NumericTag number) {
                if (!Double.isFinite(number.getAsDouble())) return false;
            } else if (value instanceof net.minecraft.nbt.IntArrayTag) {
                // Compact tables and calendars share the same aggregate memory budget.
                continue;
            } else if (value instanceof net.minecraft.nbt.ListTag strings) {
                if (!strings.isEmpty() && strings.getElementType() != net.minecraft.nbt.Tag.TAG_STRING) return false;
                for (int i = 0; i < strings.size(); i++)
                    if (strings.getString(i).length() > 2048) return false;
            } else if (!(value instanceof StringTag string) || string.getAsString().length() > 2048) return false;
        }
        var next = values.copy().merge(patch);
        if (next.size() > 256 || next.sizeInBytes() > 131072) return false;
        if (!next.equals(values)) {
            values = next;
            revision++;
        }
        return true;
    }
}
