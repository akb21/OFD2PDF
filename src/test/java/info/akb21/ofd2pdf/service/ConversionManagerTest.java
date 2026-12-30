package info.akb21.ofd2pdf.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import info.akb21.ofd2pdf.model.BatchSummary;
import info.akb21.ofd2pdf.model.ConversionResult;
import info.akb21.ofd2pdf.model.ConversionTask;
import info.akb21.ofd2pdf.model.TaskStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class ConversionManagerTest {
    @Test
    void shouldConvertTasksInParallel() throws Exception {
        AtomicInteger runningCount = new AtomicInteger();
        AtomicInteger maxRunningCount = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) -> {
            int currentRunning = runningCount.incrementAndGet();
            maxRunningCount.updateAndGet(previous -> Math.max(previous, currentRunning));
            started.countDown();
            try {
                assertTrue(started.await(1, TimeUnit.SECONDS));
                assertTrue(release.await(1, TimeUnit.SECONDS));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return new ConversionResult(ofdPath, pdfPath, TaskStatus.FAILED, "被中断", 0);
            } finally {
                runningCount.decrementAndGet();
            }
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0);
        }, 2);

        ConversionTask firstTask = task("parallel-1");
        ConversionTask secondTask = task("parallel-2");

        Thread releaseThread = new Thread(() -> {
            try {
                assertTrue(started.await(1, TimeUnit.SECONDS));
                release.countDown();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        releaseThread.start();

        BatchSummary summary = manager.convertAll(
            List.of(firstTask, secondTask),
            task -> true,
            (task, update) -> {
            }
        );

        releaseThread.join();

        assertEquals(2, summary.success());
        assertEquals(0, summary.failed());
        assertEquals(0, summary.skipped());
        assertEquals(2, maxRunningCount.get());
    }

    @Test
    void shouldSkipExistingTargetWhenOverwriteRejected() throws IOException {
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) ->
            new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0), 2
        );
        ConversionTask existingTargetTask = tempTask("existing-target");

        Files.createFile(existingTargetTask.getTargetPath());

        AtomicInteger updateCount = new AtomicInteger();
        BatchSummary summary = manager.convertAll(
            List.of(existingTargetTask),
            task -> false,
            (task, update) -> {
                applyUpdate(task, update);
                updateCount.incrementAndGet();
            }
        );

        assertEquals(0, summary.success());
        assertEquals(0, summary.failed());
        assertEquals(1, summary.skipped());
        assertEquals(TaskStatus.SKIPPED, existingTargetTask.getTaskStatus());
        assertEquals(1, updateCount.get());
    }

    @Test
    void shouldReportFailuresWithoutBlockingOtherTasks() {
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) -> {
            if (ofdPath.getFileName().toString().contains("fail")) {
                return new ConversionResult(ofdPath, pdfPath, TaskStatus.FAILED, "转换失败", 0);
            }
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0);
        }, 2);
        ConversionTask successTask = task("ok");
        ConversionTask failedTask = task("fail");

        BatchSummary summary = manager.convertAll(
            List.of(successTask, failedTask),
            task -> true,
            (task, update) -> {
                applyUpdate(task, update);
            }
        );

        assertEquals(1, summary.success());
        assertEquals(1, summary.failed());
        assertEquals(0, summary.skipped());
        assertEquals(TaskStatus.SUCCESS, successTask.getTaskStatus());
        assertEquals(TaskStatus.FAILED, failedTask.getTaskStatus());
    }

    @Test
    void shouldFailTimedOutTasksAndNotWaitForever() {
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) -> {
            try {
                Thread.sleep(TimeUnit.SECONDS.toMillis(5));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0);
        }, 1, 1, TimeUnit.SECONDS);

        ConversionTask first = task("timeout-1");
        ConversionTask second = task("timeout-2");
        List<String> messages = new ArrayList<>();

        BatchSummary summary = manager.convertAll(
            List.of(first, second),
            task -> true,
            (task, update) -> {
                applyUpdate(task, update);
                messages.add(update.message());
            }
        );

        assertEquals(2, summary.total());
        assertEquals(0, summary.success());
        assertEquals(2, summary.failed());
        assertEquals(0, summary.skipped());
        assertEquals(TaskStatus.FAILED, first.getTaskStatus());
        assertEquals(TaskStatus.FAILED, second.getTaskStatus());
        assertTrue(messages.stream().anyMatch(message -> message.equals("转换超时")), "messages=" + messages);
    }

    @Test
    void shouldStartNextWorkerTaskWithoutStaleInterrupt() {
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) -> {
            if (ofdPath.getFileName().toString().equals("timeout-1.ofd")) {
                try {
                    Thread.sleep(TimeUnit.SECONDS.toMillis(5));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return new ConversionResult(ofdPath, pdfPath, TaskStatus.FAILED, "转换超时", 0);
            }
            assertFalse(Thread.currentThread().isInterrupted());
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0);
        }, 1, 50, TimeUnit.MILLISECONDS);

        BatchSummary summary = manager.convertAll(
                List.of(task("timeout-1"), task("timeout-2")),
                task -> true,
                (task, update) -> applyUpdate(task, update)
        );

        assertEquals(1, summary.success());
        assertEquals(1, summary.failed());
        assertEquals(0, summary.skipped());
    }

    @Test
    void shouldNotCountQueueTimeTowardTaskTimeout() throws Exception {
        AtomicInteger executions = new AtomicInteger();
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) -> {
            executions.incrementAndGet();
            try {
                new CountDownLatch(1).await(250, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return new ConversionResult(ofdPath, pdfPath, TaskStatus.FAILED, "被中断", 0);
            }
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0);
        }, 1, 600, TimeUnit.MILLISECONDS);

        BatchSummary summary = manager.convertAll(
            List.of(task("queued-1"), task("queued-2"), task("queued-3")),
            task -> true,
            (task, update) -> {
                applyUpdate(task, update);
            }
        );

        assertEquals(3, executions.get());
        assertEquals(3, summary.success());
        assertEquals(0, summary.failed());
    }

    @Test
    void shouldRunConversionOnNamedDaemonThread() {
        AtomicBoolean daemonWorker = new AtomicBoolean();
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) -> {
            Thread thread = Thread.currentThread();
            daemonWorker.set(thread.isDaemon() && thread.getName().startsWith("ofd2pdf-worker-"));
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0);
        }, 1);

        manager.convertAll(List.of(task("daemon-worker")), task -> true, (task, update) -> {});

        assertTrue(daemonWorker.get());
    }

    @Test
    void shouldRenameDuplicateBatchTargets() throws IOException {
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) ->
            new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0),
            2
        );
        Path directory = Files.createTempDirectory("ofd2pdf-conflict");
        ConversionTask first = new ConversionTask(directory.resolve("A/发票.ofd"), directory.resolve("发票.pdf"));
        ConversionTask second = new ConversionTask(directory.resolve("B/发票.ofd"), directory.resolve("发票.pdf"));

        List<String> messages = new ArrayList<>();
        BatchSummary summary = manager.convertAll(
            List.of(first, second),
            task -> true,
            (task, update) -> {
                applyUpdate(task, update);
                messages.add(update.message());
            }
        );

        assertEquals(directory.resolve("发票.pdf").toAbsolutePath().normalize(), first.getTargetPath().toAbsolutePath().normalize());
        assertEquals(directory.resolve("发票_2.pdf").toAbsolutePath().normalize(), second.getTargetPath().toAbsolutePath().normalize());
        assertEquals(2, summary.success());
        assertTrue(messages.stream().anyMatch(message -> message.contains("已改为 发票_2.pdf")));
    }

    @Test
    void shouldSkipDiskTargetsWhenRenamingDuplicateBatchTargets() throws IOException {
        ConversionManager manager = new ConversionManager((ofdPath, pdfPath, overwrite) -> {
            try {
                Files.writeString(pdfPath, "converted");
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            }
            return new ConversionResult(ofdPath, pdfPath, TaskStatus.SUCCESS, "转换成功", 0);
        }, 1);
        Path directory = Files.createTempDirectory("ofd2pdf-disk-conflict");
        Path occupied = directory.resolve("发票_2.pdf");
        Files.writeString(occupied, "keep");
        ConversionTask first = new ConversionTask(directory.resolve("A/发票.ofd"), directory.resolve("发票.pdf"));
        ConversionTask second = new ConversionTask(directory.resolve("B/发票.ofd"), directory.resolve("发票.pdf"));

        BatchSummary summary = manager.convertAll(
            List.of(first, second),
            task -> true,
            (task, update) -> applyUpdate(task, update)
        );

        assertEquals(directory.resolve("发票_3.pdf"), second.getTargetPath());
        assertEquals("keep", Files.readString(occupied));
        assertEquals(2, summary.success());
    }

    @Test
    void shouldNormalizeMacTargetPathsCaseInsensitively() {
        Path upperCasePath = Path.of("/tmp/Invoice.PDF");
        Path lowerCasePath = Path.of("/tmp/invoice.pdf");

        assertEquals(
                ConversionManager.normalizedTargetKey(upperCasePath, "Mac OS X"),
                ConversionManager.normalizedTargetKey(lowerCasePath, "Mac OS X")
        );
    }

    private static ConversionTask task(String name) {
        return new ConversionTask(
            Path.of("/tmp", name + ".ofd"),
            Path.of("/tmp", name + ".pdf")
        );
    }

    private static ConversionTask tempTask(String name) throws IOException {
        Path directory = Files.createTempDirectory("ofd2pdf-" + name);
        return new ConversionTask(
            Files.createFile(directory.resolve(name + ".ofd")),
            directory.resolve(name + ".pdf")
        );
    }

    private static void applyUpdate(ConversionTask task, ConversionManager.TaskUpdate update) {
        if (update.newTargetPath() != null) {
            task.setTargetPath(update.newTargetPath());
        }
        task.setStatus(update.status());
        task.setMessage(update.message());
    }
}
