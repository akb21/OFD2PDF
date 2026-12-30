package info.akb21.ofd2pdf.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import info.akb21.ofd2pdf.model.BatchSummary;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class MainControllerTest {
    @Test
    void shouldRestoreBatchStateAndReportFailureWhenConversionThrows() {
        AtomicBoolean succeeded = new AtomicBoolean();
        AtomicBoolean finalized = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        MainController.runBatch(
            () -> {
                throw new IllegalStateException("测试异常");
            },
            summary -> succeeded.set(true),
            failure::set,
            () -> finalized.set(true)
        );

        assertFalse(succeeded.get());
        assertTrue(finalized.get());
        assertEquals("测试异常", failure.get().getMessage());
    }

    @Test
    void shouldReportSuccessOnlyAfterNormalBatchCompletion() {
        AtomicReference<BatchSummary> success = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        BatchSummary expected = new BatchSummary(1, 1, 0, 0);

        MainController.runBatch(
            () -> expected,
            success::set,
            failure::set,
            () -> {}
        );

        assertEquals(expected, success.get());
        assertEquals(null, failure.get());
    }
}
