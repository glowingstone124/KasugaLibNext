package cn.kycraft.lattice.resource;

import cn.kycraft.lattice.resource.compiler.ResourceProcessor;
import cn.kycraft.lattice.resource.compiler.ResourceScanner;
import cn.kycraft.lattice.resource.model.SourceResource;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Command-line entry point for compiling module resources into a resource pack. */
public class ResourceCompilerMain {
    /** Creates the command-line entry-point holder. */
    public ResourceCompilerMain() {}

    /**
     * Compiles resources from the source root into the target root.
     *
     * @param args source root, target root, and mod namespace in that order
     * @throws IOException when source or target files cannot be read or written
     * @throws InterruptedException when a worker scan is interrupted
     * @throws ExecutionException when a worker scan fails
     */
    public static void main(String[] args) throws IOException, InterruptedException, ExecutionException {
        File fromFolder = new File(args[0]);
        File toFolder = new File(args[1]);
        String modId = args[2];

        Path fromRoot = fromFolder.toPath().normalize();
        PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:**/module.toml");

        List<Path> allToml;
        try (Stream<Path> walk = Files.walk(fromRoot)) {
            allToml = walk
                    .filter(matcher::matches)
                    .map(Path::normalize)
                    .sorted(Comparator.comparing(p -> relativePath(fromRoot, p)))
                    .collect(Collectors.toList());
        }

        Set<Path> allParents = allToml.stream()
                .map(Path::getParent)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        // Filter to top-level module roots: no ancestor directory also contains module.toml
        List<Path> roots = allToml.stream()
                .filter(p -> allParents.stream()
                        .noneMatch(u -> !u.equals(p.getParent()) && p.getParent().startsWith(u)))
                .map(Path::getParent)
                .distinct()
                .sorted(Comparator.comparing(p -> relativePath(fromRoot, p)))
                .collect(Collectors.toList());
        Set<Path> topLevelModuleRoots = Collections.unmodifiableSet(new LinkedHashSet<>(roots));

        System.out.println("Found " + topLevelModuleRoots.size() + " module(s). Scanning resources...");

        Map<Path, Set<SourceResource>> grouped = ResourceScanner.scan(topLevelModuleRoots, modId);

        System.out.println("Grouped into " + grouped.size() + " target file(s). Processing...");

        ResourceProcessor.process(grouped, toFolder.toPath());

        System.out.println("Resource compilation complete. Output: " + toFolder.getAbsolutePath());
    }

    private static String relativePath(Path root, Path path) {
        return root.relativize(path).normalize().toString().replace('\\', '/');
    }
}
