package info.akb21.ofd2pdf.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ofdrw.converter.FontLoader;

class EmbeddedFontInstallerTest {
    @TempDir
    Path userHome;

    @AfterAll
    static void restoreStableFontMappings() throws Exception {
        EmbeddedFontInstaller.installTo(TestFonts.directory());
    }

    @Test
    void shouldResolveUnknownFontNameThroughSerifFallback() throws Exception {
        Path fontDirectory = userHome.resolve(".ofd2pdf").resolve("fonts");
        EmbeddedFontInstaller.installTo(fontDirectory);

        String similarPath = FontLoader.getInstance()
                .getReplaceSimilarFontPath("宋体", "UnknownXYZ");

        assertTrue(similarPath != null);
        assertTrue(Files.isRegularFile(Path.of(similarPath)));
    }

    @Test
    void shouldPreservePreexistingAliasesAndRegisterMissingAliases() throws Exception {
        FontLoader loader = FontLoader.getInstance();
        Map<String, String> before = new java.util.HashMap<>();
        for (String alias : new String[] {"SimHei", "宋体"}) {
            before.put(alias, loader.getSystemFontPath(alias, alias));
        }

        Path fontDirectory = userHome.resolve("fonts");
        EmbeddedFontInstaller.installTo(fontDirectory);

        for (var entry : before.entrySet()) {
            String preexisting = entry.getValue();
            String mapped = loader.getSystemFontPath(entry.getKey(), entry.getKey());
            if (preexisting != null && Files.isRegularFile(Path.of(preexisting))) {
                assertEquals(preexisting, mapped);
            } else {
                assertTrue(mapped != null);
                assertTrue(Files.isRegularFile(Path.of(mapped)));
            }
        }
    }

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
        assertAliasState(FontLoader.getInstance(), "SimHei", sans);
        assertAliasState(FontLoader.getInstance(), "SimSun", serif);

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
        assertAliasState(FontLoader.getInstance(), "黑体", sans);
    }

    @Test
    void shouldNotOverwriteExistingRealSystemFont() throws Exception {
        Path sentinel = userHome.resolve("sentinel.ttf");
        Path fontDirectory = userHome.resolve("fonts");
        EmbeddedFontInstaller.installTo(fontDirectory);
        Files.copy(
                fontDirectory.resolve("NotoSansCJKsc-Regular.otf"),
                sentinel
        );
        FontLoader.getInstance().addSystemFontMapping("SimHei", sentinel.toString());

        EmbeddedFontInstaller.installTo(userHome.resolve("fonts"));

        assertEquals(sentinel.toString(), FontLoader.getInstance().getSystemFontPath(null, "SimHei"));
    }

    @Test
    void shouldReplaceDanglingAliasMapping() throws Exception {
        FontLoader loader = FontLoader.getInstance();
        Path dangling = userHome.resolve("missing-SimHei.ttf");
        Files.writeString(dangling, "sentinel");
        loader.addSystemFontMapping("SimHei", dangling.toString());
        Files.delete(dangling);

        Path fontDirectory = userHome.resolve("fonts");
        EmbeddedFontInstaller.installTo(fontDirectory);

        assertEquals(
                fontDirectory.resolve("NotoSansCJKsc-Regular.otf").toString(),
                loader.getSystemFontPath(null, "SimHei")
        );
    }

    private static void assertAliasState(FontLoader loader, String alias, Path bundled) {
        String mapped = loader.getSystemFontPath(null, alias);
        assertTrue(mapped != null);
        assertTrue(
                Files.isRegularFile(Path.of(mapped)),
                "Alias " + alias + " should resolve to a regular file"
        );
        for (String key : new String[] { alias, alias + "-Bold", alias + "-Italic", alias + "-BoldItalic" }) {
            String mappedKey = loader.getSystemFontPath(key, key);
            assertTrue(mappedKey != null);
            assertTrue(Files.isRegularFile(Path.of(mappedKey)));
        }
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
