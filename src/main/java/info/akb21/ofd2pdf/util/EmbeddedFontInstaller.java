package info.akb21.ofd2pdf.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.ofdrw.converter.FontLoader;
import org.ofdrw.font.EmbeddedFont;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class EmbeddedFontInstaller {
    private static final Logger log = LoggerFactory.getLogger(EmbeddedFontInstaller.class);
    private static final List<String> SANS_ALIASES = List.of(
            "NotoSansCJK-Regular",
            "SimHei",
            "HeiTi",
            "MicrosoftYaHei",
            "WenQuanYi",
            "PingFang",
            "黑体",
            "微软雅黑"
    );
    private static final List<String> SERIF_ALIASES = List.of(
            "NotoSerifCJK-Regular",
            "SimSun",
            "NSimSun",
            "Songti",
            "STSong",
            "KaiTi",
            "FangSong",
            "宋体",
            "楷体",
            "仿宋"
    );

    private EmbeddedFontInstaller() {
    }

    public static void install() {
        try {
            installTo(fontDirectory());
        } catch (Exception ex) {
            log.warn("无法准备应用内置中文字体，应用将继续启动：{}", ex.getMessage(), ex);
        }
    }

    public static Path fontDirectory() {
        Path userHome = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        return userHome.resolve(".ofd2pdf").resolve("fonts");
    }

    static void installTo(Path fontDirectory) throws IOException {
        Files.createDirectories(fontDirectory);
        Path sans = installFont(fontDirectory, EmbeddedFont.SANS, "NotoSansCJKsc-Regular.otf");
        Path serif = installFont(fontDirectory, EmbeddedFont.SERIF, "NotoSerifCJKsc-Regular.otf");
        registerAliases(sans, SANS_ALIASES);
        registerAliases(serif, SERIF_ALIASES);
    }

    private static Path installFont(Path directory, String resource, String fileName) throws IOException {
        Path destination = directory.resolve(fileName);
        Path temporary = Files.createTempFile(directory, ".ofd2pdf-font-", ".tmp");
        try {
            try (InputStream font = EmbeddedFont.class.getResourceAsStream(resource)) {
                if (font == null) {
                    throw new IOException("Bundled font resource is missing: " + resource);
                }
                Files.copy(font, temporary, StandardCopyOption.REPLACE_EXISTING);
            }
            if (Files.isRegularFile(destination) && Files.size(destination) == Files.size(temporary)) {
                return destination;
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            return destination;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void registerAliases(Path font, List<String> aliases) {
        FontLoader loader = FontLoader.getInstance();
        for (String alias : aliases) {
            String existing = loader.getSystemFontPath(alias, alias);
            if (existing != null && Files.isRegularFile(Path.of(existing))) {
                continue;
            }
            // Bold/Italic aliases intentionally use the bundled Regular font because
            // the bundled fonts do not include real bold or italic weight variants.
            loader.addSystemFontMapping(alias, font.toString());
            loader.addSystemFontMapping(alias + "-Bold", font.toString());
            loader.addSystemFontMapping(alias + "-Italic", font.toString());
            loader.addSystemFontMapping(alias + "-BoldItalic", font.toString());
        }
    }
}
