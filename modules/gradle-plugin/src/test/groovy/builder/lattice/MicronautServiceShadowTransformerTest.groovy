package builder.lattice

import com.github.jengelman.gradle.plugins.shadow.transformers.TransformerContext
import org.apache.tools.zip.ZipOutputStream
import org.junit.jupiter.api.Test

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

import static org.junit.jupiter.api.Assertions.*

class MicronautServiceShadowTransformerTest {

    private static byte[] writeZip(boolean preserveFileTimestamps, Map<String, String> entries) {
        def transformer = new MicronautServiceShadowTransformer()
        entries.each { String path, String content ->
            transformer.transform(TransformerContext.builder()
                    .path(path)
                    .inputStream(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)))
                    .build())
        }
        assertTrue(transformer.hasTransformedResource())
        def output = new ByteArrayOutputStream()
        def zip = new ZipOutputStream(output)
        transformer.modifyOutputStream(zip, preserveFileTimestamps)
        zip.finish()
        zip.close()
        output.toByteArray()
    }

    private static List<String> entryNames(byte[] archive) {
        List<String> names = []
        new ZipInputStream(new ByteArrayInputStream(archive)).withCloseable { input ->
            def entry = input.nextEntry
            while (entry != null) {
                names.add(entry.name)
                entry = input.nextEntry
            }
        }
        names
    }

    @Test
    void fixedTimestampAndSortedEntriesWhenTimestampsAreNotPreserved() {
        Map<String, String> forward = ['META-INF/micronaut/a': 'a', 'META-INF/micronaut/z': 'z']
        Map<String, String> reverse = ['META-INF/micronaut/z': 'z', 'META-INF/micronaut/a': 'a']

        byte[] first = writeZip(false, forward)
        byte[] second = writeZip(false, reverse)

        assertArrayEquals(first, second)
        assertEquals(['META-INF/micronaut/a', 'META-INF/micronaut/z'], entryNames(first))
        // Local file header: DOS time at offset 10, DOS date at offset 12.
        // Shadow's constant is 1980-02-01 00:00, i.e. time 0 and date ((2 << 5) | 1) = 0x0041.
        assertEquals((byte) 0, first[10])
        assertEquals((byte) 0, first[11])
        assertEquals((byte) 0x41, first[12])
        assertEquals((byte) 0x00, first[13])
    }

    @Test
    void fixedTimestampBytesAreIdenticalAcrossTimeZones() {
        Map<String, String> entries = ['META-INF/micronaut/a': 'a', 'META-INF/micronaut/z': 'z']
        TimeZone original = TimeZone.getDefault()
        try {
            byte[] utc = writeInZone(entries, TimeZone.getTimeZone('UTC'))
            byte[] shanghai = writeInZone(entries, TimeZone.getTimeZone('Asia/Shanghai'))
            byte[] losAngeles = writeInZone(entries, TimeZone.getTimeZone('America/Los_Angeles'))
            assertArrayEquals(utc, shanghai)
            assertArrayEquals(utc, losAngeles)
        } finally {
            TimeZone.setDefault(original)
        }
    }

    private static byte[] writeInZone(Map<String, String> entries, TimeZone zone) {
        TimeZone.setDefault(zone)
        writeZip(false, entries)
    }

    @Test
    void preserveFileTimestampsKeepsCurrentTimeSemantics() {
        byte[] archive = writeZip(true, ['META-INF/micronaut/a': 'a'])
        new ZipInputStream(new ByteArrayInputStream(archive)).withCloseable { input ->
            def entry = input.nextEntry
            assertNotNull(entry)
            assertTrue(Math.abs(entry.time - System.currentTimeMillis()) < 120_000L,
                    "Expected current timestamp, got ${entry.time}")
        }
    }
}
