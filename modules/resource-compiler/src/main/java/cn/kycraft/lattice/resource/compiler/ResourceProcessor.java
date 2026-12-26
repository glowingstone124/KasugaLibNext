package cn.kycraft.lattice.resource.compiler;

import cn.kycraft.lattice.resource.model.LoadedResource;
import cn.kycraft.lattice.resource.model.SourceResource;
import cn.kycraft.lattice.resource.transformer.Transformer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.stream.Collectors;

/** Processes grouped module resources into a compiled resource-pack directory. */
public class ResourceProcessor {
    /** Creates a resource processor utility holder. */
    public ResourceProcessor() {}

    /**
     * Processes all target groups concurrently and reports failures after all tasks finish.
     *
     * @param grouped resources grouped by their compiled target path
     * @param outputRoot root directory receiving compiled resources
     * @throws InterruptedException when the calling thread is interrupted while waiting
     * @throws ExecutionException when a worker task reports an execution failure
     */
    public static void process(Map<Path, Set<SourceResource>> grouped, Path outputRoot)
            throws InterruptedException, ExecutionException {
        ForkJoinPool pool = ForkJoinPool.commonPool();

        List<Map.Entry<Path, Set<SourceResource>>> entries = new ArrayList<>(grouped.entrySet());
        entries.sort(Comparator.comparing(entry -> normalizedPath(entry.getKey())));

        List<ForkJoinTask<?>> tasks = entries.stream()
                .map(entry -> pool.submit(() -> processEntry(entry.getKey(), entry.getValue(), outputRoot)))
                .collect(Collectors.toList());

        List<Throwable> errors = new ArrayList<>();
        for (ForkJoinTask<?> task : tasks) {
            try {
                task.get();
            } catch (ExecutionException e) {
                errors.add(e.getCause() != null ? e.getCause() : e);
            }
        }

        if (!errors.isEmpty()) {
            errors.forEach(e -> System.err.println("[ERROR] " + e.getMessage()));
            throw new RuntimeException("Resource compilation failed with " + errors.size() + " error(s).");
        }
    }

    private static void processEntry(Path targetPath, Set<SourceResource> unorderedSources, Path outputRoot) {
        if (unorderedSources.isEmpty()) return;

        Set<SourceResource> sources = unorderedSources.stream()
                .sorted(SOURCE_ORDER)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        TreeSet<Transformer> transformers = sources.iterator().next().category().getTransformers();
        Path fullTarget = outputRoot.resolve(targetPath);

        // Pipeline: track the effective source set for each transformer's shouldTransform check
        Set<SourceResource> currentSources = new LinkedHashSet<>(sources);
        Set<LoadedResource> currentLoaded = null;
        boolean anyTransformApplied = false;

        for (Transformer transformer : transformers) {
            if (!transformer.shouldTransform(currentSources)) continue;

            // Lazy load: only read bytes on first transformer hit
            if (currentLoaded == null) {
                currentLoaded = sources.stream()
                        .map(sr -> {
                            try {
                                return new LoadedResource(sr, Files.readAllBytes(sr.file().toPath()));
                            } catch (IOException e) {
                                throw new RuntimeException("Failed to read: " + sr.file(), e);
                            }
                        })
                        .collect(Collectors.toCollection(LinkedHashSet::new));
            }

            currentLoaded = transformer.transform(currentLoaded);
            anyTransformApplied = true;

            // Update effective sources for the next transformer's shouldTransform
            currentSources = currentLoaded.stream()
                    .map(LoadedResource::source)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        try {
            if (!anyTransformApplied) {
                if (sources.size() == 0) return;
                if (sources.size() == 1) {
                    SourceResource src = sources.iterator().next();
                    Files.createDirectories(fullTarget.getParent());
                    Files.copy(src.file().toPath(), fullTarget, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    throwConflict(sources, fullTarget);
                }
            } else {
                if (currentLoaded == null || currentLoaded.isEmpty()) return;
                if (currentLoaded.size() == 1) {
                    LoadedResource result = currentLoaded.iterator().next();
                    Files.createDirectories(fullTarget.getParent());
                    Files.write(fullTarget, result.data());
                } else {
                    throwConflict(sources, fullTarget);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to write: " + fullTarget, e);
        }
    }

    private static final Comparator<SourceResource> SOURCE_ORDER = Comparator
            .comparing((SourceResource s) -> normalizedPath(s.relativePath()))
            .thenComparing(s -> s.category().getFolderName())
            .thenComparing(SourceResource::namespace)
            .thenComparing(s -> normalizedPath(s.file().toPath().toAbsolutePath()));

    private static String normalizedPath(Path path) {
        return path.normalize().toString().replace('\\', '/');
    }

    private static void throwConflict(Set<SourceResource> sources, Path target) {
        String sourceFiles = sources.stream()
                .sorted(SOURCE_ORDER)
                .map(s -> s.file().toString())
                .collect(Collectors.joining(", "));
        throw new RuntimeException(
                "Unable to resolve the conflict. Source: [" + sourceFiles + "], Target: [" + target + "]");
    }
}
