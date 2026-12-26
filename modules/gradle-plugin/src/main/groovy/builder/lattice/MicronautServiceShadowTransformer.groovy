package builder.lattice

import com.github.jengelman.gradle.plugins.shadow.relocation.RelocateClassContext
import com.github.jengelman.gradle.plugins.shadow.relocation.Relocator
import com.github.jengelman.gradle.plugins.shadow.transformers.ResourceTransformer
import com.github.jengelman.gradle.plugins.shadow.transformers.TransformerContext
import org.apache.tools.zip.ZipEntry
import org.apache.tools.zip.ZipOutputStream
import org.gradle.api.file.FileTreeElement
import org.jetbrains.annotations.NotNull

import java.nio.file.Path
import java.nio.file.Paths
import java.util.Calendar
import java.util.GregorianCalendar

class MicronautServiceShadowTransformer implements ResourceTransformer {
    private final Map<String, byte[]> resources = new LinkedHashMap<>()

    MicronautServiceShadowTransformer() {
    }

    @Override
    boolean canTransformResource(@NotNull FileTreeElement fileTreeElement) {
        return fileTreeElement.path.startsWith("META-INF/micronaut")
    }

    @Override
    void transform(@NotNull TransformerContext transformerContext) throws IOException {
        String relocatedPath  = transformerContext.path
        String transformed = relocatedPath.split("/").collect { String segment ->
            for (final def relocator in transformerContext.relocators) {
                if(relocator.canRelocateClass(segment)) {
                    return relocator.relocateClass(new RelocateClassContext(segment))
                }
            }
            return segment
        }.join("/")
        resources[transformed] = transformerContext.getInputStream().bytes
    }

    @Override
    boolean hasTransformedResource() {
        return !resources.isEmpty()
    }

    @Override
    void modifyOutputStream(@NotNull ZipOutputStream zipOutputStream, boolean preserveFileTimestamps) throws IOException {
        resources.entrySet().sort { it.key }.each { Map.Entry<String, byte[]> resource ->
            ZipEntry entry = new ZipEntry(resource.key)
            if (!preserveFileTimestamps) {
                // Mirror Shadow's zipEntry(preserveLastModified = false): 1980-02-01 00:00 local.
                // Ant converts to DOS time using the local calendar, so every timezone emits the same DOS fields.
                entry.setTime(new GregorianCalendar(1980, Calendar.FEBRUARY, 1, 0, 0, 0).timeInMillis)
            }
            zipOutputStream.putNextEntry(entry)
            zipOutputStream.write(resource.value)
            zipOutputStream.closeEntry()
        }
    }
}
