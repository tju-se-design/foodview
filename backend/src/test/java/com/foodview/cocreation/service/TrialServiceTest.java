package com.foodview.cocreation.service;

import com.foodview.cocreation.entity.TrialSupplyEntity;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrialServiceTest {
    @Test
    void feedbackWindowIncludesStartButNotEnd() {
        var trial = new TrialSupplyEntity();
        trial.setStatus("IN_PROGRESS");
        var start = LocalDateTime.of(2027, 1, 1, 0, 0);
        trial.setStartAt(start);
        trial.setEndAt(start.plusDays(1));
        assertFalse(TrialService.active(trial, start.minusNanos(1)));
        assertTrue(TrialService.active(trial, start));
        assertTrue(TrialService.active(trial, trial.getEndAt().minusNanos(1)));
        assertFalse(TrialService.active(trial, trial.getEndAt()));
        trial.setStatus("ENDED");
        assertFalse(TrialService.active(trial, start.plusHours(1)));
    }
}
