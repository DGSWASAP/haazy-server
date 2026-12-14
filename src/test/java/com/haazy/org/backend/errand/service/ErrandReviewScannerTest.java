package com.haazy.org.backend.errand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.errand.repository.ErrandActionRepository;
import com.haazy.org.backend.errand.repository.ErrandActionRepository.DueAction;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;

class ErrandReviewScannerTest {
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void oneDelayedReviewDoesNotLogDatabaseDetailsOrStopTheBatch(CapturedOutput output) {
        var actions = mock(ErrandActionRepository.class);
        var workflow = mock(ErrandWorkflowService.class);
        var scanner = new ErrandReviewScanner(actions, workflow, Clock.systemUTC());
        when(actions.findDue(any(), any(), any())).thenReturn(List.of(due(1L), due(2L)));
        when(workflow.escalateIfOverdue(1L, 1L)).thenThrow(new CannotAcquireLockException("synthetic SQL detail"));
        when(workflow.escalateIfOverdue(2L, 2L)).thenReturn(true);

        assertThat(scanner.scanDue()).isEqualTo(1);
        assertThat(output.getAll()).contains("Unable to escalate errand action", "CannotAcquireLockException")
                .doesNotContain("synthetic SQL detail");
    }

    private DueAction due(Long id) {
        return new DueAction() {
            public Long getId() { return id; }
            public Long getErrandId() { return id; }
        };
    }
}
