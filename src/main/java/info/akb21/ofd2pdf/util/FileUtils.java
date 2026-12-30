package info.akb21.ofd2pdf.util;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class FileUtils {
    private FileUtils() {
    }

    public static boolean isOfdFile(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return false;
        }
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ofd");
    }

    public static Set<Path> uniquePaths(Collection<Path> input) {
        Set<Path> unique = new LinkedHashSet<>();
        for (Path path : input) {
            if (path != null) {
                unique.add(path.toAbsolutePath().normalize());
            }
        }
        return unique;
    }

    public static ScanResult collectOfdFiles(Collection<Path> input, boolean recursive) {
        List<Path> files = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Path path : uniquePaths(input)) {
            if (Files.isDirectory(path)) {
                scanDirectory(path, recursive, files, warnings);
            } else if (isOfdFile(path)) {
                files.add(path);
            }
        }
        files.sort(Path::compareTo);
        return new ScanResult(files, warnings);
    }

    private static void scanDirectory(
            Path directory,
            boolean recursive,
            List<Path> files,
            List<String> warnings
    ) {
        int maxDepth = recursive ? Integer.MAX_VALUE : 1;
        try {
            Files.walkFileTree(directory, java.util.EnumSet.noneOf(java.nio.file.FileVisitOption.class), maxDepth,
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                            if (attributes.isRegularFile()
                                    && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ofd")) {
                                files.add(file.toAbsolutePath().normalize());
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException error) {
                            warnings.add(file + ": " + error.getMessage());
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException | SecurityException error) {
            warnings.add(directory + ": " + error.getMessage());
        }
    }

    public record ScanResult(List<Path> files, List<String> warnings) {
        public ScanResult {
            files = List.copyOf(files);
            warnings = List.copyOf(warnings);
        }
    }
}
