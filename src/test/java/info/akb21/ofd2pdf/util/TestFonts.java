package info.akb21.ofd2pdf.util;

import java.nio.file.Files;
import java.nio.file.Path;

final class TestFonts {
    private static final Path DIRECTORY = createDirectory();

    private TestFonts() {
    }

    static Path directory() {
        return DIRECTORY;
    }

    static void install() throws Exception {
        EmbeddedFontInstaller.installTo(DIRECTORY);
        try (var files = Files.list(DIRECTORY)) {
            files.forEach(path -> path.toFile().deleteOnExit());
        }
    }

    private static Path createDirectory() {
        try {
            Path directory = Files.createTempDirectory("ofd2pdf-test-fonts");
            directory.toFile().deleteOnExit();
            return directory;
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }
}
