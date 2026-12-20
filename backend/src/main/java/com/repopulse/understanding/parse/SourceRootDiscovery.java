package com.repopulse.understanding.parse;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public class SourceRootDiscovery {

    public record DiscoveryResult(
            List<Path> sourceRoots,
            List<Path> javaFiles,
            int filesSkipped,
            boolean fileLimitReached
    ) {}

    public DiscoveryResult discover(Path repoRoot, int maxFiles, long maxFileBytes) throws IOException {
        Path normalizedRoot = repoRoot.toAbsolutePath().normalize();
        List<Path> sourceRoots = new ArrayList<>();

        try (Stream<Path> walk = Files.walk(normalizedRoot, Integer.MAX_VALUE)) {
            walk.filter(Files::isDirectory)
                    .filter(dir -> !Files.isSymbolicLink(dir))
                    .filter(dir -> isWithinRoot(normalizedRoot, dir))
                    .filter(dir -> !isIgnoredPath(normalizedRoot, dir))
                    .filter(this::isMainJavaRoot)
                    .sorted()
                    .forEach(sourceRoots::add);
        }

        if (sourceRoots.isEmpty()) {
            return new DiscoveryResult(List.of(), List.of(), 0, false);
        }

        List<Path> candidateFiles = new ArrayList<>();
        for (Path root : sourceRoots) {
            try (Stream<Path> files = Files.walk(root, Integer.MAX_VALUE)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> !Files.isSymbolicLink(p))
                        .filter(p -> isWithinRoot(normalizedRoot, p))
                        .filter(p -> p.getFileName().toString().endsWith(".java"))
                        .forEach(candidateFiles::add);
            }
        }

        candidateFiles.sort(Comparator.comparing(p -> toRelativeUnixPath(normalizedRoot, p)));

        List<Path> accepted = new ArrayList<>();
        int skipped = 0;
        boolean limitReached = false;

        for (Path file : candidateFiles) {
            long size = Files.size(file);
            if (size > maxFileBytes) {
                skipped++;
                continue;
            }
            if (accepted.size() >= maxFiles) {
                limitReached = true;
                break;
            }
            accepted.add(file);
        }

        return new DiscoveryResult(sourceRoots, accepted, skipped, limitReached);
    }

    private boolean isMainJavaRoot(Path dir) {
        String unix = dir.toString().replace('\\', '/');
        return unix.endsWith("/src/main/java") || unix.equals("src/main/java");
    }

    private boolean isIgnoredPath(Path root, Path path) {
        String rel = "/" + toRelativeUnixPath(root, path) + "/";
        return rel.contains("/src/test/")
                || rel.contains("/target/")
                || rel.contains("/build/")
                || rel.contains("/node_modules/")
                || rel.contains("/.git/");
    }

    private boolean isWithinRoot(Path root, Path candidate) {
        try {
            Path realCandidate = candidate.toRealPath();
            Path realRoot = root.toRealPath();
            return realCandidate.startsWith(realRoot);
        } catch (IOException ex) {
            return false;
        }
    }

    public static String toRelativeUnixPath(Path root, Path file) {
        return root.toAbsolutePath().normalize()
                .relativize(file.toAbsolutePath().normalize())
                .toString()
                .replace('\\', '/');
    }
}
