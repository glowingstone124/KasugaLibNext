package cn.kycraft.lattice;

import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class NightlyUpdatesTest {
    private static final String LEGACY = "1.0.0-nightly-7f9a7ec69220";
    private static final String FIRST = "1.0.0-nightly-20261221-7c411ca58e78";
    private static final String LAST = "1.0.0-nightly-20261221-5772aa7e96fb";

    @Test
    void acceptsPublishedNightlyFormatsAndSkipsOtherChannelsAndLocalBuilds() {
        assertTrue(NightlyUpdates.isNightly(LEGACY));
        assertTrue(NightlyUpdates.isNightly(FIRST));
        assertFalse(NightlyUpdates.isNightly("1.0.0-nightly-20261221-local"));
        assertFalse(NightlyUpdates.isNightly("1.0.0-internal-20261221-7c411ca58e78"));
        assertFalse(NightlyUpdates.isNightly("1.0.0-nightly-20260230-7c411ca58e78"));
        assertFalse(NightlyUpdates.isNightly("1.0.0-release"));
    }

    @Test
    void usesPublicationOrderEvenWhenTheNewerCommitSortsFirst() throws Exception {
        byte[] xml = metadata(LAST);
        NightlyUpdates.Update update = NightlyUpdates.findUpdate(FIRST, xml).orElseThrow();
        assertEquals(FIRST, update.current());
        assertEquals(LAST, update.latest());
        assertEquals("https://maven.kycraft.cn/maven/nightly/cn/kycraft/lattice/lattice/"
                + LAST + "/lattice-" + LAST + ".jar", update.downloadUrl());
        assertEquals(LAST, NightlyUpdates.findUpdate(LEGACY, xml).orElseThrow().latest());
    }

    @Test
    void skipsCurrentUnlistedAndNewerBuilds() throws Exception {
        assertTrue(NightlyUpdates.findUpdate(LAST, metadata(LAST)).isEmpty());
        assertTrue(NightlyUpdates.findUpdate(LAST, metadata(FIRST)).isEmpty());
        assertTrue(NightlyUpdates.findUpdate("1.0.0-nightly-20261222-aaaaaaaaaaaa", metadata(LAST)).isEmpty());
    }

    @Test
    void rejectsInvalidMetadataAndUntrustedDownloadPaths() {
        assertThrows(IOException.class, () -> NightlyUpdates.findUpdate(FIRST, metadata("../../other.jar")));
        assertThrows(IOException.class, () -> NightlyUpdates.findUpdate(FIRST, metadata("1.0.0-nightly-aaaaaaaaaaaa")));
        assertThrows(SAXException.class, () -> NightlyUpdates.findUpdate(FIRST,
                "<!DOCTYPE metadata><metadata/>".getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] metadata(String latest) {
        return """
                <metadata>
                  <groupId>cn.kycraft.lattice</groupId>
                  <artifactId>lattice</artifactId>
                  <versioning>
                    <latest>%s</latest>
                    <versions>
                      <version>%s</version>
                      <version>%s</version>
                      <version>%s</version>
                    </versions>
                  </versioning>
                </metadata>
                """.formatted(latest, LEGACY, FIRST, LAST).getBytes(StandardCharsets.UTF_8);
    }
}
