package info.akb21.ofd2pdf.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ofdrw.converter.FontLoader;

class EmbeddedFontInstallerTest {
    @TempDir
    Path userHome;

    @Test
    void shouldInstallFontsPrivatelyAndRegisterAliasesIdempotently() throws Exception {
        Path fontDirectory = userHome.resolve(".ofd2pdf").resolve("fonts");
        EmbeddedFontInstaller.installTo(fontDirectory);
        Set<String> fileNames;
        try (var files = Files.list(fontDirectory)) {
            fileNames = files.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }

        assertEquals(Set.of("NotoSansCJKsc-Regular.otf", "NotoSerifCJKsc-Regular.otf"), fileNames);
        Path sans = fontDirectory.resolve("NotoSansCJKsc-Regular.otf");
        Path serif = fontDirectory.resolve("NotoSerifCJKsc-Regular.otf");
        assertTrue(Files.size(sans) > 1_000_000);
        assertEquals(sans.toString(), FontLoader.getInstance().getSystemFontPath(null, "SimHei"));
        assertEquals(sans.toString(), FontLoader.getInstance().getSystemFontPath(null, "SimHei-Bold"));
        assertEquals(serif.toString(), FontLoader.getInstance().getSystemFontPath(null, "SimSun"));

        EmbeddedFontInstaller.installTo(fontDirectory);

        try (var files = Files.list(fontDirectory)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void shouldReplaceCorruptFontFile() throws Exception {
        Path fontDirectory = userHome.resolve(".ofd2pdf").resolve("fonts");
        Files.createDirectories(fontDirectory);
        Path sans = fontDirectory.resolve("NotoSansCJKsc-Regular.otf");
        Files.writeString(sans, "damaged");

        EmbeddedFontInstaller.installTo(fontDirectory);

        assertTrue(Files.size(sans) > 1_000_000);
        assertEquals(sans.toString(), FontLoader.getInstance().getSystemFontPath(null, "黑体"));
    }

    @Test
    void shouldNotThrowWhenUserHomeCannotBeUsed() {
        String originalUserHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", "\u0000");
            EmbeddedFontInstaller.install();
        } finally {
            if (originalUserHome == null) {
                System.clearProperty("user.home");
            } else {
                System.setProperty("user.home", originalUserHome);
            }
        }
    }
}
