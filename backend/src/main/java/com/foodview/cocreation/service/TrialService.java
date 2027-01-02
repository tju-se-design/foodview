package com.foodview.cocreation.service;

import com.foodview.account.security.DataScopeChecker;
import com.foodview.cocreation.TrialPeriod;
import com.foodview.cocreation.dto.TrialDTO;
import com.foodview.cocreation.entity.TrialFeedbackEntity;
import com.foodview.cocreation.entity.TrialSupplyEntity;
import com.foodview.cocreation.mapper.TrialFeedbackMapper;
import com.foodview.cocreation.mapper.TrialSupplyMapper;
import com.foodview.cocreation.vo.TrialVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.dish.service.DishService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TrialService {
    private final TrialSupplyMapper trials;
    private final TrialFeedbackMapper feedback;
    private final DishService dishes;
    private final DataScopeChecker scope;

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TrialVO create(Long user, String jti, TrialDTO.Create form) {
        var period = new TrialPeriod(form.startAt(), form.endAt());
        var dish = form.stallDishId();
        var canteen = dishes.trialCanteen(dish);
        scope.assertCanteenAccess(user, jti, canteen);
        var row = new TrialSupplyEntity();
        row.setStallDishId(dish);
        row.setCreatorId(user);
        row.setDescription(text(form.description()));
        row.setStatus("IN_PROGRESS");
        row.setStartAt(period.startAt());
        row.setEndAt(period.endAt());
        row.setDishArchiveId(dishes.startTrialSupply(dish, canteen, period.startAt(), period.endAt()));
        try {
            trials.insert(row);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.TRIAL_ALREADY_IN_PROGRESS);
        }
        return view(row);
    }

    public TrialVO current(Long user, String jti, Long dish) {
        var account = scope.requireActiveSession(user, jti);
        if ("CANTEEN_ADMIN".equals(account.getRole())) {
            scope.assertCanteenAccess(user, jti, dishes.trialCanteen(dish));
        } else {
            dishes.requireListed(dish);
        }
        var row = trials.current(dish);
        return row == null ? null : view(row);
    }

    private static TrialVO view(TrialSupplyEntity row) {
        return new TrialVO(row.getId(), row.getStallDishId(), row.getStatus(), row.getDescription(),
                row.getStartAt(), row.getEndAt(), active(row, now()));
    }

    static boolean active(TrialSupplyEntity row, LocalDateTime time) {
        return "IN_PROGRESS".equals(row.getStatus()) && !time.isBefore(row.getStartAt())
                && time.isBefore(row.getEndAt());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void submit(Long user, String jti, Long id, TrialDTO.Feedback form) {
        scope.requireActiveSession(user, jti);
        var row = locked(id);
        if (!active(row, now())) {
            throw new BizException(ErrorCode.TRIAL_STATE_INVALID);
        }
        var dish = dishes.requireListed(row.getStallDishId());
        if (!"TRIAL_LIMITED".equals(dish.supplyStatus())) {
            throw new BizException(ErrorCode.TRIAL_STATE_INVALID);
        }
        var item = new TrialFeedbackEntity();
        item.setStudentId(user);
        item.setTrialSupplyId(id);
        item.setTasteScore(form.tasteScore());
        item.setPriceScore(form.priceScore());
        item.setPortionScore(form.portionScore());
        item.setSupplyScore(form.supplyScore());
        item.setHygieneScore(form.hygieneScore());
        item.setWantPromote(form.wantPromote());
        item.setComment(text(form.comment()));
        try {
            feedback.insert(item);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.TRIAL_FEEDBACK_DUPLICATE);
        }
    }

    private static String text(String value) {
        if (value != null && value.codePointCount(0, value.length()) > 500) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不能超过 500 字");
        }
        return value == null ? null : value.strip();
    }

    private TrialSupplyEntity locked(Long id) {
        var row = trials.lock(id);
        if (row == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return row;
    }

    @Transactional
    public void end(Long user, String jti, Long id) {
        var row = locked(id);
        scope.assertCanteenAccess(user, jti, dishes.trialCanteen(row.getStallDishId()));
        var time = now();
        if (!active(row, time)) {
            throw new BizException(ErrorCode.TRIAL_STATE_INVALID);
        }
        finish(row, time);
    }

    public List<Long> due() {
        return trials.due(now());
    }

    @Transactional
    public void expire(Long id) {
        var row = locked(id);
        if ("IN_PROGRESS".equals(row.getStatus()) && !now().isBefore(row.getEndAt())) {
            finish(row, row.getEndAt());
        }
    }

    private void finish(TrialSupplyEntity row, LocalDateTime time) {
        dishes.finishTrialOffShelf(row.getStallDishId(), row.getStartAt(), row.getEndAt());
        row.setStatus("ENDED");
        row.setEndedAt(time);
        trials.updateById(row);
    }
}
