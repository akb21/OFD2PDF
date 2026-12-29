package info.akb21.ofd2pdf.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import info.akb21.ofd2pdf.model.TaskStatus;
import info.akb21.ofd2pdf.service.OfdrwConverterService;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ofdrw.layout.OFDDoc;
import org.ofdrw.layout.element.Paragraph;

class EmbeddedFontConversionTest {
    @TempDir
    Path tempDirectory;

    @Test
    void shouldPreserveChineseTextUsingBundledCjkFonts() throws Exception {
        Path userHome = tempDirectory.resolve("home");
        Files.createDirectories(userHome);
        String originalUserHome = System.getProperty("user.home");
        System.setProperty("user.home", userHome.toString());
        try {
            EmbeddedFontInstaller.install();
            Path source = tempDirectory.resolve("source.ofd");
            Path target = tempDirectory.resolve("target.pdf");
            try (OFDDoc document = new OFDDoc(source)) {
                document.add(new Paragraph("内置字体转换验证"));
            }

            var result = new OfdrwConverterService().convert(source, target, true);

            assertEquals(TaskStatus.SUCCESS, result.status());
            try (var pdf = Loader.loadPDF(target.toFile())) {
                assertEquals("内置字体转换验证", new PDFTextStripper().getText(pdf).trim());
            }
        } finally {
            if (originalUserHome == null) {
                System.clearProperty("user.home");
            } else {
                System.setProperty("user.home", originalUserHome);
            }
        }
    }
}
