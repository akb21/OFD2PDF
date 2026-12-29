package info.akb21.ofd2pdf.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmbeddedFontInstallerTest {
    @TempDir
    Path userHome;

    @Test
    void shouldInstallBundledFontsWithPdfExporterAliasesAndStyleVariants() throws Exception {
        Path fontDirectory = userHome.resolve(".fonts");
        EmbeddedFontInstaller.installTo(fontDirectory);
        Set<String> fileNames;
        try (var files = Files.list(fontDirectory)) {
            fileNames = files.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }

        assertEquals(8, fileNames.size());
        assertTrue(fileNames.stream().anyMatch(name -> name.contains("NotoSansCJK-Regular")));
        assertTrue(fileNames.stream().anyMatch(name -> name.contains("NotoSerifCJK-Regular")));
        assertTrue(fileNames.stream().anyMatch(name -> name.contains("SimSun")));
        assertTrue(fileNames.stream().anyMatch(name -> name.contains("SimHei")));
        String sansFont = fileNames.stream()
                .filter(name -> name.contains("NotoSansCJK-Regular") && name.endsWith(".otf"))
                .findFirst()
                .orElseThrow();
        assertTrue(Files.size(fontDirectory.resolve(sansFont)) > 1_000_000);

        EmbeddedFontInstaller.installTo(fontDirectory);

        try (var files = Files.list(fontDirectory)) {
            assertEquals(8, files.count());
        }
    }
}
