package com.foodview.cocreation;

import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;

import java.time.Duration;
import java.time.LocalDateTime;

/** FR-323：按实际时长判断试供期，不能按跨越的自然日数计算。 */
public record TrialPeriod(LocalDateTime startAt, LocalDateTime endAt) {

    private static final Duration MIN_DURATION = Duration.ofDays(1);
    private static final Duration MAX_DURATION = Duration.ofDays(14);

    public TrialPeriod {
        if (startAt == null || endAt == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请填写试供开始和结束时间");
        }
        Duration duration = Duration.between(startAt, endAt);
        if (duration.compareTo(MIN_DURATION) < 0 || duration.compareTo(MAX_DURATION) > 0) {
            throw new BizException(ErrorCode.TRIAL_DURATION_INVALID);
        }
    }
}
