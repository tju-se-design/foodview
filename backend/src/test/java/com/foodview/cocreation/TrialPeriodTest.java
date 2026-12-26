package com.foodview.cocreation;

import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TrialPeriodTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 31, 23, 30);

    @ParameterizedTest
    @ValueSource(strings = {"2027-01-01T23:30", "2027-01-02T00:15", "2027-01-14T23:30"})
    void acceptsBothLimitsAndFractionalDays(LocalDateTime end) {
        TrialPeriod period = new TrialPeriod(START, end);
        assertEquals(START, period.startAt());
        assertEquals(end, period.endAt());
    }

    // TC-CO-04 加上秒级越界、起止相同和倒序。
    @ParameterizedTest
    @ValueSource(strings = {
            "2027-01-01T23:29", "2027-01-01T23:29:59",
            "2027-01-14T23:31", "2027-01-14T23:30:01",
            "2026-12-31T23:30", "2026-12-31T23:29"
    })
    void rejectsInvalidDurationWithBusinessCode4003(LocalDateTime end) {
        BizException error = assertThrows(BizException.class, () -> new TrialPeriod(START, end));
        var response = new GlobalExceptionHandler().handleBiz(error);
        assertEquals(400, response.getStatusCode().value());
        assertEquals(4003, response.getBody().code());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsMissingTimeAsInvalidParameter(boolean missingStart) {
        BizException error = assertThrows(BizException.class,
                () -> new TrialPeriod(missingStart ? null : START, missingStart ? START : null));
        assertEquals(ErrorCode.INVALID_PARAM, error.getErrorCode());
    }
}
