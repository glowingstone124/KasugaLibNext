package cn.kycraft.lattice.resource.compiler;

import cn.kycraft.lattice.resource.ResourceCompilerMain;
import cn.kycraft.lattice.resource.model.SourceResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeterministicResourceCompilationTest {

    @Test
    void scannerOutputDoesNotDependOnModuleRootSetOrder(@TempDir Path temporaryDirectory) throws Exception {
        Path root = temporaryDirectory.resolve("resources");
        writeModule(root.resolve("z-module"), Map.of(
                "assets/kuayue/lang/en_us.json", "{\"z\":\"z-module\"}",
                "assets/kuayue/models/mineable/axe.json", "{\"z\":\"z-module\"}"));
        writeModule(root.resolve("a-module"), Map.of(
                "assets/kuayue/lang/en_us.json", "{\"a\":\"a-module\"}",
                "assets/kuayue/models/mineable/axe.json", "{\"a\":\"a-module\"}"));

        Set<Path> forward = new LinkedHashSet<>();
        forward.add(root.resolve("a-module"));
        forward.add(root.resolve("z-module"));
        Set<Path> reverse = new LinkedHashSet<>();
        reverse.add(root.resolve("z-module"));
        reverse.add(root.resolve("a-module"));

        Map<Path, Set<SourceResource>> first = ResourceScanner.scan(forward, "kuayue");
        Map<Path, Set<SourceResource>> second = ResourceScanner.scan(reverse, "kuayue");

        assertEquals(new ArrayList<>(first.keySet()), new ArrayList<>(second.keySet()));
        for (Path target : first.keySet()) {
            List<Path> firstFiles = first.get(target).stream()
                    .map(sr -> sr.file().toPath().toAbsolutePath().normalize())
                    .collect(Collectors.toList());
            List<Path> secondFiles = second.get(target).stream()
                    .map(sr -> sr.file().toPath().toAbsolutePath().normalize())
                    .collect(Collectors.toList());
            assertEquals(firstFiles, secondFiles);
            List<Path> sorted = new ArrayList<>(firstFiles);
            sorted.sort((left, right) -> left.toString().replace('\\', '/')
                    .compareTo(right.toString().replace('\\', '/')));
            assertEquals(sorted, firstFiles);
        }
    }

    @Test
    void repeatedCompilationProducesIdenticalBytes(@TempDir Path temporaryDirectory) throws Exception {
        Path resources = temporaryDirectory.resolve("resources");
        writeModule(resources.resolve("z-module"), Map.of(
                "assets/kuayue/lang/en_us.json", "{\"b\":\"z\",\"a\":\"z\",\"items\":[\"z\"]}",
                "assets/kuayue/lang/ja_jp.json", "{\"b\":\"z\",\"a\":\"z\"}",
                "assets/kuayue/lang/zh_cn.json", "{\"b\":\"z\",\"a\":\"z\"}",
                "assets/kuayue/models/mineable/axe.json", "{\"b\":\"z\",\"a\":\"z\"}",
                "assets/kuayue/models/mineable/pickaxe.json", "{\"b\":\"z\",\"a\":\"z\"}"));
        writeModule(resources.resolve("a-module"), Map.of(
                "assets/kuayue/lang/en_us.json", "{\"a\":\"a\",\"b\":\"a\",\"items\":[\"a\"]}",
                "assets/kuayue/lang/ja_jp.json", "{\"a\":\"a\",\"b\":\"a\"}",
                "assets/kuayue/lang/zh_cn.json", "{\"a\":\"a\",\"b\":\"a\"}",
                "assets/kuayue/models/mineable/axe.json", "{\"a\":\"a\",\"b\":\"a\"}",
                "assets/kuayue/models/mineable/pickaxe.json", "{\"a\":\"a\",\"b\":\"a\"}",
                "scripts/packages/qj-motion/index.js", "module.exports = 'a';"));

        Path first = temporaryDirectory.resolve("out-first");
        Path second = temporaryDirectory.resolve("out-second");
        ResourceCompilerMain.main(new String[]{resources.toString(), first.toString(), "kuayue"});
        ResourceCompilerMain.main(new String[]{resources.toString(), second.toString(), "kuayue"});

        Map<String, byte[]> firstFiles = readTree(first);
        Map<String, byte[]> secondFiles = readTree(second);
        assertEquals(firstFiles.keySet(), secondFiles.keySet());
        assertTrue(firstFiles.containsKey("assets/kuayue/lang/en_us.json"));
        for (String path : firstFiles.keySet()) {
            assertArrayEquals(firstFiles.get(path), secondFiles.get(path), path);
        }
        String merged = new String(firstFiles.get("assets/kuayue/lang/en_us.json"), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(merged.indexOf("\"a\"") < merged.indexOf("\"b\""), merged);
        assertTrue(merged.contains("\"a\": \"z\""), merged);
        assertTrue(merged.contains("\"items\": [\n    \"a\",\n    \"z\"\n  ]"), merged);
    }

    private static void writeModule(Path moduleRoot, Map<String, String> files) throws IOException {
        Files.createDirectories(moduleRoot);
        Files.writeString(moduleRoot.resolve("module.toml"), "");
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path file = moduleRoot.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue());
        }
    }

    private static Map<String, byte[]> readTree(Path root) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.filter(Files::isRegularFile).collect(Collectors.toList())) {
                files.put(root.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
            }
        }
        return files;
    }
}
