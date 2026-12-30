package info.akb21.ofd2pdf.service;

import info.akb21.ofd2pdf.model.ConversionResult;
import info.akb21.ofd2pdf.model.TaskStatus;
import info.akb21.ofd2pdf.util.EmbeddedFontInstaller;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.zip.ZipException;
import org.ofdrw.core.text.font.CT_Font;
import org.ofdrw.reader.OFDReader;
import org.ofdrw.converter.export.OFDExporter;
import org.ofdrw.converter.export.PDFExporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OfdrwConverterService implements OfdConverterService {
    private static final Logger log = LoggerFactory.getLogger(OfdrwConverterService.class);

    private enum FailureReason {
        CORRUPT_OFD("OFD 文件损坏或不是有效的 OFD 文件"),
        ENCRYPTED("文件已加密，暂不支持转换"),
        SOURCE_MISSING("源文件不存在或已被移动"),
        ACCESS_DENIED("文件无访问权限"),
        TARGET_EXISTS("目标文件已存在"),
        TARGET_NOT_WRITABLE("目标文件不可写"),
        IO_ERROR("文件读写失败"),
        UNKNOWN("转换失败");

        private final String message;

        FailureReason(String message) {
            this.message = message;
        }
    }

    private static final class ConversionException extends IOException {
        private final FailureReason reason;

        private ConversionException(FailureReason reason) {
            super(reason.message);
            this.reason = reason;
        }
    }

    @Override
    public ConversionResult convert(Path ofdPath, Path pdfPath, boolean overwrite) {
        long start = System.currentTimeMillis();
        try {
            validateInput(ofdPath);
            prepareOutput(pdfPath, overwrite);

            Path absoluteTarget = pdfPath.toAbsolutePath();
            Path parent = absoluteTarget.getParent();
            if (parent == null) {
                throw new IOException("目标文件没有父目录");
            }
            Files.createDirectories(parent);

            Path tmp = Files.createTempFile(parent, ".ofd2pdf-", ".tmp");
            Files.delete(tmp);
            try {
                throwIfInterrupted();
                try (OFDReader reader = new OFDReader(ofdPath)) {
                    applyPrivateCjkFontFallbacks(reader);
                    try (OFDExporter exporter = new PDFExporter(reader, tmp)) {
                        exporter.export();
                    }
                }
                throwIfInterrupted();
                try {
                    throwIfInterrupted();
                    if (overwrite) {
                        Files.move(tmp, absoluteTarget,
                            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } else {
                        Files.move(tmp, absoluteTarget, StandardCopyOption.ATOMIC_MOVE);
                    }
                } catch (AtomicMoveNotSupportedException ex) {
                    if (overwrite) {
                        Files.move(tmp, absoluteTarget, StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        Files.move(tmp, absoluteTarget);
                    }
                }
            } finally {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // Cleanup must not replace the original conversion error.
                }
            }

            log.info("转换成功: {} -> {}，耗时 {} ms", ofdPath, absoluteTarget, elapsed(start));
            return new ConversionResult(ofdPath, absoluteTarget, TaskStatus.SUCCESS, "转换成功", elapsed(start));
        } catch (Exception ex) {
            log.error("转换失败: {}", ofdPath, ex);
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.FAILED, mapErrorMessage(ex), elapsed(start));
        }
    }

    private void validateInput(Path ofdPath) throws NoSuchFileException {
        if (ofdPath == null || Files.notExists(ofdPath)) {
            throw new NoSuchFileException(ofdPath == null ? "<null>" : ofdPath.toString(), null, "源文件不存在");
        }
        if (!Files.isRegularFile(ofdPath)) {
            throw new IllegalArgumentException("源路径不是文件");
        }
    }

    private void prepareOutput(Path pdfPath, boolean overwrite) throws IOException {
        if (pdfPath == null) {
            throw new IllegalArgumentException("目标路径不能为空");
        }
        Path parent = pdfPath.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        if (Files.exists(pdfPath)) {
            if (!overwrite) {
                throw new ConversionException(FailureReason.TARGET_EXISTS);
            }
            if (!Files.isWritable(pdfPath)) {
                throw new ConversionException(FailureReason.TARGET_NOT_WRITABLE);
            }
        }
    }

    private String mapErrorMessage(Exception ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof ConversionException conversionException) {
                return conversionException.reason.message;
            }
            if (current instanceof ZipException) {
                return FailureReason.CORRUPT_OFD.message;
            }
            if (current instanceof NoSuchFileException) {
                return FailureReason.SOURCE_MISSING.message;
            }
            if (current instanceof AccessDeniedException) {
                return FailureReason.ACCESS_DENIED.message;
            }
            if (isEncryptionException(current)) {
                return FailureReason.ENCRYPTED.message;
            }
            String message = current.getMessage();
            if (message != null) {
                String lowerMessage = message.toLowerCase(Locale.ROOT);
                if (message.contains("文档结构解析异常") || lowerMessage.contains("invalid zip")) {
                    return FailureReason.CORRUPT_OFD.message;
                }
            }
            current = current.getCause();
        }

        String exactMessage = ex.getMessage();
        if ("转换已取消（超时）".equals(exactMessage)) {
            return exactMessage;
        }

        if (ex instanceof FileAlreadyExistsException) {
            return FailureReason.TARGET_EXISTS.message;
        }

        if (ex instanceof IOException) {
            String reason = briefReason(ex);
            return FailureReason.IO_ERROR.message + "：" + reason;
        }

        String reason = briefReason(ex);
        if (reason.isBlank()) {
            return FailureReason.UNKNOWN.message;
        }
        return FailureReason.UNKNOWN.message + "：" + reason;
    }

    private void throwIfInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("转换已取消（超时）");
        }
    }

    private void applyPrivateCjkFontFallbacks(OFDReader reader) {
        Path fontDirectory = EmbeddedFontInstaller.fontDirectory();
        Path sans = fontDirectory.resolve("NotoSansCJKsc-Regular.otf");
        Path serif = fontDirectory.resolve("NotoSerifCJKsc-Regular.otf");
        if (!Files.isRegularFile(sans) || !Files.isRegularFile(serif)) {
            return;
        }
        for (CT_Font font : reader.getResMgt().getFonts()) {
            String name = ((font.getFamilyName() == null ? "" : font.getFamilyName()) + " " + font.getFontName())
                    .toLowerCase(Locale.ROOT);
            boolean useSerif = Boolean.TRUE.equals(font.getSerif())
                    || name.contains("song")
                    || name.contains("serif")
                    || name.contains("kai")
                    || name.contains("fang")
                    || name.contains("宋")
                    || name.contains("楷")
                    || name.contains("仿");
            font.setFamilyName((useSerif ? serif : sans).toAbsolutePath().toString());
        }
    }

    private boolean isEncryptionException(Throwable ex) {
        String name = ex.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        String message = ex.getMessage();
        String text = ((message == null ? "" : message) + " " + name).toLowerCase(Locale.ROOT);
        return text.contains("encrypt")
            || text.contains("encrypted")
            || text.contains("加密")
            || text.contains("密码");
    }

    private String briefReason(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return message.length() <= 200 ? message : message.substring(0, 200);
    }

    private long elapsed(long start) {
        return System.currentTimeMillis() - start;
    }
}
