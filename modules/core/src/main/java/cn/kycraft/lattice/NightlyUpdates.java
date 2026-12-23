package cn.kycraft.lattice;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLConfig;
import org.slf4j.Logger;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shares one background Maven lookup between the startup log and client logins. */
final class NightlyUpdates {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String REPOSITORY = "https://maven.kycraft.cn/maven/nightly/cn/kycraft/lattice/lattice/";
    private static final Pattern NIGHTLY = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+-nightly-(?:([0-9]{8})-)?[0-9a-f]{12}");
    private static final int MAX_BYTES = 256 * 1024;
    private static volatile CompletableFuture<Optional<Update>> result = CompletableFuture.completedFuture(Optional.empty());

    private NightlyUpdates() {}

    record Update(String current, String latest) {
        String downloadUrl() {
            return REPOSITORY + latest + "/lattice-" + latest + ".jar";
        }
    }

    static void start(String current) {
        if (!isNightly(current) || !FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.VERSION_CHECK)) return;
        result = CompletableFuture.supplyAsync(() -> {
            try {
                Optional<Update> update = findUpdate(current, fetchMetadata());
                if (update.isPresent()) {
                    Update available = update.get();
                    LOGGER.info("Lattice nightly update available: {} -> {}. Download: {}",
                            current, available.latest(), available.downloadUrl());
                } else {
                    LOGGER.info("No newer published Lattice nightly found for {}", current);
                }
                return update;
            } catch (IOException | SAXException | ParserConfigurationException | RuntimeException failure) {
                LOGGER.warn("Could not check for Lattice nightly updates: {}", failure.toString());
                return Optional.empty();
            }
        });
    }

    static CompletableFuture<Optional<Update>> result() {
        return result;
    }

    private static byte[] fetchMetadata() throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(REPOSITORY + "maven-metadata.xml")
                .toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + status);
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new IOException("Oversized Maven metadata");
                return bytes;
            }
        } finally {
            connection.disconnect();
        }
    }

    static boolean isNightly(String version) {
        Matcher match = NIGHTLY.matcher(version);
        if (!match.matches()) return false;
        if (match.group(1) == null) return true; // Legacy nightly without a UTC date.
        try {
            LocalDate.parse(match.group(1), DateTimeFormatter.BASIC_ISO_DATE);
            return true;
        } catch (DateTimeParseException invalidDate) {
            return false;
        }
    }

    static Optional<Update> findUpdate(String current, byte[] metadata)
            throws ParserConfigurationException, IOException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        DocumentBuilder parser = factory.newDocumentBuilder();
        parser.setErrorHandler(new DefaultHandler());
        Document document = parser.parse(new ByteArrayInputStream(metadata));
        if (!"cn.kycraft.lattice".equals(value(document, "groupId")) || !"lattice".equals(value(document, "artifactId"))) {
            throw new IOException("Unexpected Maven coordinates");
        }
        String latest = value(document, "latest");
        if (!isNightly(latest)) throw new IOException("Invalid nightly version");
        if (current.equals(latest)) return Optional.empty();

        // CI appends versions in publication order. Two builds on the same day have unordered SHA suffixes.
        NodeList versions = document.getElementsByTagName("version");
        boolean foundCurrent = false;
        for (int i = 0; i < versions.getLength(); i++) {
            String version = versions.item(i).getTextContent().trim();
            if (current.equals(version)) foundCurrent = true;
            if (latest.equals(version)) {
                return foundCurrent ? Optional.of(new Update(current, latest)) : Optional.empty();
            }
        }
        throw new IOException("Latest nightly missing from published versions");
    }

    private static String value(Document document, String tag) throws IOException {
        NodeList nodes = document.getElementsByTagName(tag);
        if (nodes.getLength() != 1) throw new IOException("Expected one " + tag + " in Maven metadata");
        return nodes.item(0).getTextContent().trim();
    }
}
