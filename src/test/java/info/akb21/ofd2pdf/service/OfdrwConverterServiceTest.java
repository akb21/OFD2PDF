package info.akb21.ofd2pdf.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import info.akb21.ofd2pdf.model.ConversionResult;
import info.akb21.ofd2pdf.model.TaskStatus;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.ofdrw.layout.OFDDoc;
import org.ofdrw.layout.element.Paragraph;

class OfdrwConverterServiceTest {
    private final OfdrwConverterService service = new OfdrwConverterService();

    @Test
    void shouldPreserveExistingTargetWhenCorruptOfdFails() throws Exception {
        Path directory = Files.createTempDirectory("ofd2pdf-corrupt");
        Path source = directory.resolve("corrupt.ofd");
        Path target = directory.resolve("corrupt.pdf");
        Files.write(source, "not a zip".getBytes(StandardCharsets.UTF_8));
        Files.writeString(target, "sentinel");

        ConversionResult result = service.convert(source, target, true);

        assertEquals(TaskStatus.FAILED, result.status());
        assertEquals("sentinel", Files.readString(target));
        assertFalse(hasTempFiles(directory));
    }

    @Test
    void shouldNotCreatePartialTargetWhenCorruptOfdFails() throws Exception {
        Path directory = Files.createTempDirectory("ofd2pdf-corrupt");
        Path source = directory.resolve("corrupt.ofd");
        Path target = directory.resolve("corrupt.pdf");
        Files.write(source, "not a zip".getBytes(StandardCharsets.UTF_8));

        ConversionResult result = service.convert(source, target, true);

        assertEquals(TaskStatus.FAILED, result.status());
        assertFalse(Files.exists(target));
        assertFalse(hasTempFiles(directory));
    }

    @Test
    void shouldRejectExistingTargetWhenOverwriteIsFalse() throws Exception {
        Path directory = Files.createTempDirectory("ofd2pdf-existing");
        Path source = directory.resolve("source.ofd");
        Path target = directory.resolve("target.pdf");
        Files.write(source, "not a zip".getBytes(StandardCharsets.UTF_8));
        Files.writeString(target, "existing");

        ConversionResult result = service.convert(source, target, false);

        assertEquals(TaskStatus.FAILED, result.status());
        assertEquals("目标文件已存在", result.message());
    }

    @Test
    void shouldClassifyMissingSourceAndCorruptZip() throws Exception {
        Path directory = Files.createTempDirectory("ofd2pdf-errors");
        Path missing = directory.resolve("missing.ofd");
        ConversionResult missingResult = service.convert(missing, directory.resolve("missing.pdf"), true);

        Path corrupt = directory.resolve("corrupt.ofd");
        Files.write(corrupt, "not a zip".getBytes(StandardCharsets.UTF_8));
        ConversionResult corruptResult = service.convert(corrupt, directory.resolve("corrupt.pdf"), true);

        assertEquals("源文件不存在或已被移动", missingResult.message());
        assertEquals("OFD 文件损坏或不是有效的 OFD 文件", corruptResult.message());
    }

    @Test
    void shouldNotClassifyZipNamedPathAsCorruptArchive() throws Exception {
        Path directory = Files.createTempDirectory("ofd2pdf-zip-path");
        Path source = directory.resolve("source.ofd");
        Path pathComponent = Files.createFile(directory.resolve("zipfile.ofd"));
        Files.write(source, "valid source placeholder".getBytes(StandardCharsets.UTF_8));

        ConversionResult result = service.convert(source, pathComponent.resolve("target.pdf"), true);

        assertEquals(TaskStatus.FAILED, result.status());
        assertEquals("目标文件已存在", result.message());
    }

    @Test
    void shouldNotPublishOutputWhenThreadIsAlreadyInterrupted() throws Exception {
        Path directory = Files.createTempDirectory("ofd2pdf-interrupted");
        Path source = directory.resolve("source.ofd");
        Path target = directory.resolve("target.pdf");
        try (OFDDoc document = new OFDDoc(source)) {
            document.add(new Paragraph("中断转换"));
        }

        Thread.currentThread().interrupt();
        ConversionResult result;
        try {
            result = service.convert(source, target, true);
        } finally {
            Thread.interrupted();
        }

        assertEquals(TaskStatus.FAILED, result.status());
        assertEquals("转换已取消（超时）", result.message());
        assertFalse(Files.exists(target));
        assertFalse(hasTempFiles(directory));
    }

    private boolean hasTempFiles(Path directory) throws Exception {
        try (Stream<Path> files = Files.list(directory)) {
            return files.anyMatch(path ->
                path.getFileName().toString().startsWith(".ofd2pdf-")
            );
        }
    }
}
