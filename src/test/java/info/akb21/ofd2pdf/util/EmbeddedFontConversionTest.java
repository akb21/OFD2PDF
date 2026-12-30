package info.akb21.ofd2pdf.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import info.akb21.ofd2pdf.model.TaskStatus;
import info.akb21.ofd2pdf.service.OfdrwConverterService;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ofdrw.layout.OFDDoc;
import org.ofdrw.layout.element.Paragraph;
import org.ofdrw.font.Font;
import org.ofdrw.converter.FontLoader;

class EmbeddedFontConversionTest {
    @TempDir
    Path tempDirectory;

    @AfterAll
    static void restoreStableFontMappings() throws Exception {
        EmbeddedFontInstaller.installTo(TestFonts.directory());
    }

    @Test
    void shouldResolveUnknownFontNameThroughSerifFallback() throws Exception {
        TestFonts.install();

        String resolved = FontLoader.getInstance()
                .getReplaceSimilarFontPath("宋体", "UnknownXYZ");

        assertTrue(resolved != null);
        assertTrue(Files.isRegularFile(Path.of(resolved)));
    }

    @Test
    void shouldPreserveChineseTextUsingBundledCjkFonts() throws Exception {
        TestFonts.install();
        Path source = tempDirectory.resolve("source.ofd");
        Path target = tempDirectory.resolve("target.pdf");
        try (OFDDoc document = new OFDDoc(source)) {
            Path serif = TestFonts.directory().resolve("NotoSerifCJKsc-Regular.otf");
            document.add(new Paragraph("内置字体转换验证", new Font("宋体", "宋体", serif)));
        }

        var result = new OfdrwConverterService().convert(source, target, true);

        assertEquals(TaskStatus.SUCCESS, result.status());
        try (var pdf = Loader.loadPDF(target.toFile())) {
            assertEquals("内置字体转换验证", new PDFTextStripper().getText(pdf).trim());
        }
    }

    @Test
    void shouldPreserveChineseTextWithUnknownFontNameAndSongFamily() throws Exception {
        Path source = tempDirectory.resolve("unknown-font-name.ofd");
        Path target = tempDirectory.resolve("unknown-font-name.pdf");
        TestFonts.install();
        String resolved = FontLoader.getInstance()
                .getReplaceSimilarFontPath("宋体", "UnknownXYZ");
        assertTrue(resolved != null);
        assertTrue(Files.isRegularFile(Path.of(resolved)));
        try (OFDDoc document = new OFDDoc(source)) {
            document.add(new Paragraph(
                    "未知字体中文回退",
                    new Font("UnknownXYZ", "宋体", Path.of(resolved))
            ));
        }

        var result = new OfdrwConverterService().convert(source, target, true);

        assertEquals(TaskStatus.SUCCESS, result.status());
        try (var pdf = Loader.loadPDF(target.toFile())) {
            assertEquals("未知字体中文回退", new PDFTextStripper().getText(pdf).trim());
        }
    }
}
