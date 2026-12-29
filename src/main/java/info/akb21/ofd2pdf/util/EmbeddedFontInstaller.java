package info.akb21.ofd2pdf.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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
    private static final List<String> FONT_STYLES = List.of("-Bold", "-Italic", "-BoldItalic");

    private EmbeddedFontInstaller() {
    }

    public static void install() throws IOException {
        Path userHome = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        Path fontDirectory = FontLoader.getSystemFontDirs().stream()
                .map(path -> path.toAbsolutePath().normalize())
                .filter(path -> path.startsWith(userHome))
                .findFirst()
                .orElseThrow(() -> new IOException("No user font directory is available"));
        installTo(fontDirectory);
    }

    static void installTo(Path fontDirectory) throws IOException {
        Files.createDirectories(fontDirectory);

        installFont(fontDirectory, EmbeddedFont.SANS, SANS_ALIASES);
        installFont(fontDirectory, EmbeddedFont.SERIF, SERIF_ALIASES);
    }

    private static void installFont(Path fontDirectory, String resource, List<String> aliases) throws IOException {
        String fileName = "ofd2pdf-" + String.join("-", aliases);
        Path regularFont = fontDirectory.resolve(fileName + ".otf");
        if (Files.notExists(regularFont)) {
            try (InputStream font = EmbeddedFont.class.getResourceAsStream(resource)) {
                if (font == null) {
                    throw new IOException("Bundled font resource is missing: " + resource);
                }
                Files.copy(font, regularFont);
            }
        }

        for (String style : FONT_STYLES) {
            Path styledFont = fontDirectory.resolve(fileName + style + ".otf");
            if (Files.notExists(styledFont)) {
                try {
                    Files.createLink(styledFont, regularFont);
                } catch (UnsupportedOperationException | IOException ex) {
                    if (Files.notExists(styledFont)) {
                        Files.copy(regularFont, styledFont);
                    }
                }
            }
        }

        log.info("Installed bundled CJK font aliases in {}", fontDirectory);
    }
}
