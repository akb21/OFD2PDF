package info.akb21.ofd2pdf.service;

import info.akb21.ofd2pdf.model.BatchSummary;
import info.akb21.ofd2pdf.model.ConversionResult;
import info.akb21.ofd2pdf.model.ConversionTask;
import info.akb21.ofd2pdf.model.TaskStatus;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.concurrent.ConcurrentHashMap;

public class ConversionManager {
    private final OfdConverterService converterService;
    private final int parallelism;
    private final long timeout;
    private final TimeUnit timeoutUnit;
    private static final AtomicInteger THREAD_SEQUENCE = new AtomicInteger();

    public ConversionManager(OfdConverterService converterService) {
        this(converterService, Math.max(1, Runtime.getRuntime().availableProcessors()));
    }

    public ConversionManager(OfdConverterService converterService, int parallelism) {
        this(converterService, parallelism, 5, TimeUnit.MINUTES);
    }

    public ConversionManager(OfdConverterService converterService, int parallelism, long timeoutSeconds) {
        this(converterService, parallelism, timeoutSeconds, TimeUnit.SECONDS);
    }

    public ConversionManager(OfdConverterService converterService, int parallelism, long timeout, TimeUnit timeoutUnit) {
        this.converterService = converterService;
        this.parallelism = Math.max(1, parallelism);
        if (timeout <= 0) {
            throw new IllegalArgumentException("超时时间必须大于零");
        }
        this.timeout = timeout;
        this.timeoutUnit = timeoutUnit == null ? TimeUnit.MINUTES : timeoutUnit;
    }

    /**
     * Handler is called by worker threads.
     * The handler must be thread-safe; JavaFX consumers must wrap UI updates in Platform.runLater().
     */
    public BatchSummary convertAll(
            List<ConversionTask> tasks,
            Function<ConversionTask, Boolean> overwriteDecider,
            BiConsumer<ConversionTask, TaskUpdate> updateHandler
    ) {
        List<PreparedTask> executableTasks = new ArrayList<>();
        int skipped = 0;

        Map<ConversionTask, Path> resolvedTargets = resolveBatchTargetConflicts(tasks, updateHandler);

        for (ConversionTask task : tasks) {
            Path targetPath = resolvedTargets.get(task);
            if (Files.exists(targetPath)) {
                boolean overwrite = overwriteDecider.apply(task);
                if (!overwrite) {
                    updateHandler.accept(task, new TaskUpdate(TaskStatus.SKIPPED, "目标文件已存在，已跳过"));
                    skipped++;
                    continue;
                }
                executableTasks.add(new PreparedTask(task, targetPath, true));
            } else {
                executableTasks.add(new PreparedTask(task, targetPath, false));
            }
        }

        BatchSummary executionSummary = executePreparedTasks(executableTasks, updateHandler);

        return new BatchSummary(
            tasks.size(),
            executionSummary.success(),
            executionSummary.failed(),
            skipped + executionSummary.skipped()
        );
    }

    private Map<ConversionTask, Path> resolveBatchTargetConflicts(
            List<ConversionTask> tasks,
            BiConsumer<ConversionTask, TaskUpdate> updateHandler
    ) {
        Map<ConversionTask, Path> resolvedTargets = new HashMap<>();
        Set<String> reserved = new HashSet<>();
        for (ConversionTask task : tasks) {
            String key = normalizedTargetKey(task.getTargetPath());
            reserved.add(key);
        }

        Map<String, Integer> seen = new HashMap<>();
        for (ConversionTask task : tasks) {
            String key = normalizedTargetKey(task.getTargetPath());
            int occurrence = seen.getOrDefault(key, 0) + 1;
            seen.put(key, occurrence);
            if (occurrence == 1) {
                resolvedTargets.put(task, task.getTargetPath());
                continue;
            }

            Path current = resolvedTargets.getOrDefault(task, task.getTargetPath());
            Path renamed = uniqueSuffixPath(current, reserved, occurrence);
            reserved.add(normalizedTargetKey(renamed));
            resolvedTargets.put(task, renamed);
            updateHandler.accept(
                task,
                new TaskUpdate(TaskStatus.PENDING, "输出重名，已改为 " + renamed.getFileName(), renamed)
            );
        }
        return resolvedTargets;
    }

    private Path uniqueSuffixPath(
            Path original,
            Set<String> reserved,
            int occurrence
    ) {
        String fileName = original.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String extension = dot > 0 ? fileName.substring(dot) : "";
        int suffix = Math.max(2, occurrence);

        while (true) {
            String candidateName = base + "_" + suffix + extension;
            Path candidate = original.resolveSibling(candidateName);
            String candidateKey = normalizedTargetKey(candidate);
            if (!reserved.contains(candidateKey) && Files.notExists(candidate)) {
                return candidate;
            }
            suffix++;
        }
    }

    private String normalizedTargetKey(Path target) {
        return normalizedTargetKey(target, System.getProperty("os.name", ""));
    }

    static String normalizedTargetKey(Path target, String osName) {
        Path normalized = target.toAbsolutePath().normalize();
        String value = normalized.toString();
        String normalizedOsName = osName.toLowerCase(Locale.ROOT);
        if (normalizedOsName.startsWith("windows")
                || normalizedOsName.startsWith("mac")
                || normalizedOsName.startsWith("darwin")) {
            value = value.toLowerCase(Locale.ROOT);
        }
        return value;
    }

    /**
     * Handler is called by worker threads.
     * The handler must be thread-safe; JavaFX consumers must wrap UI updates in Platform.runLater().
     */
    /**
     * Runs each timeout from the moment its worker starts. Some exporters may ignore interruption and
     * remain active until they finish naturally; the converter checks interruption before publishing output.
     */
    private BatchSummary executePreparedTasks(
            List<PreparedTask> preparedTasks,
            BiConsumer<ConversionTask, TaskUpdate> updateHandler
    ) {
        if (preparedTasks.isEmpty()) {
            return new BatchSummary(0, 0, 0, 0);
        }

        ExecutorService executor = Executors.newFixedThreadPool(
            Math.min(parallelism, preparedTasks.size()),
            daemonThreadFactory("ofd2pdf-worker")
        );
        ScheduledExecutorService watchdog = Executors.newScheduledThreadPool(
            1,
            daemonThreadFactory("ofd2pdf-watchdog")
        );
        try {
            Set<ConversionTask> timedOutTasks = ConcurrentHashMap.newKeySet();
            Map<ConversionTask, Future<?>> taskFutures = new ConcurrentHashMap<>();
            List<Future<TaskStatus>> futures = new ArrayList<>();
            for (PreparedTask task : preparedTasks) {
                FutureTask<TaskStatus> future = new FutureTask<>(
                    () -> runTask(
                        task.task(),
                        task.targetPath(),
                        task.overwrite(),
                        updateHandler,
                        watchdog,
                        timedOutTasks,
                        taskFutures
                    )
                );
                taskFutures.put(task.task(), future);
                executor.execute(future);
                futures.add(future);
            }
            int success = 0;
            int failed = 0;
            int skipped = 0;

            for (int i = 0; i < futures.size(); i++) {
                Future<TaskStatus> future = futures.get(i);
                ConversionTask task = preparedTasks.get(i).task();
                TaskStatus status = getTaskStatus(
                    future,
                    task,
                    updateHandler,
                    timedOutTasks
                );
                if (status == TaskStatus.SUCCESS) {
                    success++;
                } else if (status == TaskStatus.SKIPPED) {
                    skipped++;
                } else {
                    failed++;
                }
            }
            return new BatchSummary(preparedTasks.size(), success, failed, skipped);
        } finally {
            watchdog.shutdownNow();
            executor.shutdown();
            try {
                if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException ex) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private TaskStatus getTaskStatus(
            Future<TaskStatus> future,
            ConversionTask task,
            BiConsumer<ConversionTask, TaskUpdate> updateHandler,
            Set<ConversionTask> timedOutTasks
    ) {
        try {
            return future.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("转换被中断", ex);
        } catch (ExecutionException ex) {
            String message = "转换执行失败";
            Throwable cause = ex.getCause();
            if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) {
                message = "转换执行失败：" + cause.getMessage();
            }
            updateHandler.accept(task, new TaskUpdate(TaskStatus.FAILED, message));
            return TaskStatus.FAILED;
        } catch (CancellationException ex) {
            timedOutTasks.add(task);
            updateHandler.accept(task, new TaskUpdate(TaskStatus.FAILED, "转换超时"));
            return TaskStatus.FAILED;
        }
    }

    private TaskStatus runTask(
            ConversionTask task,
            Path targetPath,
            boolean overwrite,
            BiConsumer<ConversionTask, TaskUpdate> updateHandler,
            ScheduledExecutorService watchdog,
            Set<ConversionTask> timedOutTasks,
            Map<ConversionTask, Future<?>> taskFutures
    ) {
        // Clear a stale interrupt before entering conversion; watchdog cancellation of a prior
        // FutureTask can otherwise leave pool workers with an interrupt that belongs to the prior task.
        Thread.interrupted();
        ScheduledFuture<?> timeoutFuture = watchdog.schedule(() -> {
            timedOutTasks.add(task);
            Future<?> future = taskFutures.get(task);
            if (future != null) {
                future.cancel(true);
            }
        }, timeout, timeoutUnit);
        try {
            updateHandler.accept(task, new TaskUpdate(TaskStatus.RUNNING, "正在转换"));

            ConversionResult result = converterService.convert(task.getSourcePath(), targetPath, overwrite);
            // Narrow race: conversion may publish the product atomically, then timeout wins before
            // this check; such a result is reported FAILED even though the output file exists.
            if (timedOutTasks.contains(task)) {
                return TaskStatus.FAILED;
            }
            updateHandler.accept(task, new TaskUpdate(result.status(), result.message()));
            return result.status();
        } finally {
            timeoutFuture.cancel(false);
            Thread.interrupted();
        }
    }

    public record TaskUpdate(TaskStatus status, String message, Path newTargetPath) {
        public TaskUpdate(TaskStatus status, String message) {
            this(status, message, null);
        }
    }

    private record PreparedTask(ConversionTask task, Path targetPath, boolean overwrite) {
    }

    private static ThreadFactory daemonThreadFactory(String prefix) {
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + THREAD_SEQUENCE.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
