package cn.kycraft.lattice.resource.transformer;

import cn.kycraft.lattice.resource.category.AllResourceCategory;
import cn.kycraft.lattice.resource.category.ResourceCategory;
import cn.kycraft.lattice.resource.model.LoadedResource;
import cn.kycraft.lattice.resource.model.SourceResource;
import cn.kycraft.lattice.resource.transformer.impl.JsonMergeTransformer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonMergeTransformerTest {

    private final JsonMergeTransformer transformer = new JsonMergeTransformer();

    @Test
    void outputIsStableForShuffledInputsAndUsesFullRelativePathOrder(@TempDir Path temporaryDirectory) throws IOException {
        ResourceCategory category = AllResourceCategory.get("assets");
        Path alphaFile = temporaryDirectory.resolve("module-a/alpha/en_us.json");
        Path betaFile = temporaryDirectory.resolve("module-b/beta/en_us.json");
        Files.createDirectories(alphaFile.getParent());
        Files.createDirectories(betaFile.getParent());
        Files.writeString(alphaFile, "{}");
        Files.writeString(betaFile, "{}");

        LoadedResource alpha = new LoadedResource(
                new SourceResource(category, Path.of("alpha/en_us.json"), alphaFile.toFile(), "kuayue"),
                "{\"z\":1,\"value\":\"alpha\",\"a\":2}".getBytes(StandardCharsets.UTF_8));
        LoadedResource beta = new LoadedResource(
                new SourceResource(category, Path.of("beta/en_us.json"), betaFile.toFile(), "kuayue"),
                "{\"value\":\"beta\",\"z\":1,\"a\":2}".getBytes(StandardCharsets.UTF_8));

        Set<LoadedResource> firstOrder = new LinkedHashSet<>(List.of(beta, alpha));
        Set<LoadedResource> secondOrder = new LinkedHashSet<>(List.of(alpha, beta));

        byte[] first = transformer.transform(firstOrder).iterator().next().data();
        byte[] second = transformer.transform(secondOrder).iterator().next().data();

        assertArrayEquals(first, second);
        String json = new String(first, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"value\": \"beta\""), json);
        assertTrue(json.indexOf("\"a\"") < json.indexOf("\"value\""), json);
        assertTrue(json.indexOf("\"value\"") < json.indexOf("\"z\""), json);
    }

    @Test
    void outputIsStableWhenSameRelativePathComesFromDifferentModules(@TempDir Path temporaryDirectory) throws IOException {
        ResourceCategory category = AllResourceCategory.get("lang");
        Path moduleA = temporaryDirectory.resolve("module-a/en_us.json");
        Path moduleB = temporaryDirectory.resolve("module-b/en_us.json");
        Files.createDirectories(moduleA.getParent());
        Files.createDirectories(moduleB.getParent());
        Files.writeString(moduleA, "{}");
        Files.writeString(moduleB, "{}");

        LoadedResource a = new LoadedResource(
                new SourceResource(category, Path.of("en_us.json"), moduleA.toFile(), "kuayue"),
                "{\"key\":\"a\"}".getBytes(StandardCharsets.UTF_8));
        LoadedResource b = new LoadedResource(
                new SourceResource(category, Path.of("en_us.json"), moduleB.toFile(), "kuayue"),
                "{\"key\":\"b\"}".getBytes(StandardCharsets.UTF_8));

        byte[] first = transformer.transform(new LinkedHashSet<>(List.of(b, a))).iterator().next().data();
        byte[] second = transformer.transform(new LinkedHashSet<>(List.of(a, b))).iterator().next().data();

        assertArrayEquals(first, second);
        String json = new String(first, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"key\": \"b\""), json);
    }
}
