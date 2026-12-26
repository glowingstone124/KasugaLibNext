package cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry;

import org.jetbrains.annotations.NotNull;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.zip.ZipEntry;

/**
 * One member of a model archive. The record retains its arguments; it does not
 * copy the contents or provide a separate buffer position. It has no close
 * operation of its own. Use it while its archive is open.
 *
 * @param file owning archive
 * @param name name associated with this lookup: normalized for name queries, original for entry queries
 * @param entry underlying ZIP entry metadata
 * @param buffer shared member bytes and cursor
 */
public record ZipResource(ZipHelper file, String name, ZipEntry entry, ByteBuffer buffer) {

    /**
     * Compares archive, lookup name and entry. Buffer contents and position do not participate.
     *
     * @param obj object to compare
     * @return whether the other resource has equal archive, name and entry values
     */
    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (!(obj instanceof ZipResource other)) return false;
        return Objects.equals(file, other.file) &&
                Objects.equals(name, other.name) &&
                Objects.equals(entry, other.entry);
    }

    /**
     * Hashes the archive, name and entry, independently of the buffer.
     *
     * @return hash consistent with resource equality
     */
    @Override
    public int hashCode() {
        return Objects.hash(file, name, entry);
    }

    /**
     * Identifies the resource by its archive origin followed by its lookup name.
     *
     * @return diagnostic description of the member
     */
    @Override
    public @NotNull String toString() {
        return "ZipResource {" + file.getPath().toString() + "#" + name + "}";
    }
}
