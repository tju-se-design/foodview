package com.foodview.feedback.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.security.JwtService;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.api.PageResult;
import com.foodview.common.exception.BizException;
import com.foodview.dish.service.DishService;
import com.foodview.feedback.dto.ReviewDTO;
import com.foodview.feedback.dto.ReviewDTO.ProblemType;
import com.foodview.feedback.dto.ReviewDTO.TicketStatus;
import com.foodview.feedback.entity.FeedbackTicketEntity;
import com.foodview.feedback.entity.ReviewEntity;
import com.foodview.feedback.entity.TicketLogEntity;
import com.foodview.feedback.mapper.FeedbackTicketMapper;
import com.foodview.feedback.mapper.ReviewMapper;
import com.foodview.feedback.mapper.TicketLogMapper;
import com.foodview.feedback.vo.ReviewVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class ReviewService {

    private final ReviewMapper reviews;
    private final FeedbackTicketMapper tickets;
    private final TicketLogMapper logs;
    private final DishService dishes;
    private final DataScopeChecker scope;
    private final ObjectMapper json;
    private final Clock clock;

    @Autowired
    public ReviewService(ReviewMapper reviews, FeedbackTicketMapper tickets, TicketLogMapper logs,
                         DishService dishes, DataScopeChecker scope, ObjectMapper json) {
        this(reviews, tickets, logs, dishes, scope, json, Clock.system(JwtService.APP_ZONE));
    }

    ReviewService(ReviewMapper reviews, FeedbackTicketMapper tickets, TicketLogMapper logs,
                  DishService dishes, DataScopeChecker scope, ObjectMapper json, Clock clock) {
        this.reviews = reviews;
        this.tickets = tickets;
        this.logs = logs;
        this.dishes = dishes;
        this.scope = scope;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(rollbackFor = Exception.class)
    public ReviewVO.Created createReview(Long studentId, String jti, ReviewDTO dto) {
        requireStudent(studentId, jti);
        String content = dto.content();
        if (content != null && content.codePointCount(0, content.length()) > 1000) {
            throw new BizException(ErrorCode.INVALID_PARAM, "评价正文不能超过 1000 个字符");
        }
        List<ProblemType> problems = dto.problemTypes() == null ? List.of() : dto.problemTypes().stream().distinct().toList();
        if (problems.contains(ProblemType.OTHER) && (content == null || content.isBlank())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "选择其他问题时须填写文字说明");
        }
        var now = LocalDateTime.ofInstant(clock.instant(), JwtService.APP_ZONE).truncatedTo(ChronoUnit.SECONDS);
        var dish = dishes.requireReviewable(dto.stallDishId(), now);
        String problemJson = json.writeValueAsString(problems);
        var review = new ReviewEntity();
        review.setStudentId(studentId);
        review.setStallDishId(dish.stallDishId());
        review.setDishArchiveId(dish.dishArchiveId());
        review.setReviewDate(now.toLocalDate());
        review.setTasteScore(dto.tasteScore().intValueExact());
        review.setPriceScore(dto.priceScore().intValueExact());
        review.setPortionScore(dto.portionScore().intValueExact());
        review.setSupplyScore(dto.supplyScore().intValueExact());
        review.setHygieneScore(dto.hygieneScore().intValueExact());
        review.setContent(content);
        review.setProblemTypes(problemJson);
        review.setCreatedAt(now);
        review.setUpdatedAt(now);
        try {
            reviews.insert(review);
        } catch (DuplicateKeyException ex) {
            // 仅评价插入的同日唯一键冲突属于重复评价，后续建单异常不能伪装成 3001。
            throw new BizException(ErrorCode.REVIEW_ALREADY_EXISTS_TODAY);
        }
        Long ticketId = null;
        if (!problems.isEmpty()) {
            var ticket = new FeedbackTicketEntity();
            ticket.setReviewId(review.getId());
            ticket.setStallDishId(dish.stallDishId());
            ticket.setStallId(dish.stallId());
            ticket.setCanteenId(dish.canteenId());
            ticket.setAuthorId(studentId);
            ticket.setProblemTypes(problemJson);
            ticket.setSubmittedAt(now);
            ticket.setCreatedAt(now);
            ticket.setUpdatedAt(now);
            tickets.insert(ticket);
            ticketId = ticket.getId();
            var log = new TicketLogEntity();
            log.setTicketId(ticketId);
            log.setToStatus(TicketStatus.PENDING.name());
            log.setOperatorId(studentId);
            log.setPublicNote("评价已提交，等待受理");
            log.setCreatedAt(now);
            logs.insert(log);
        }
        return new ReviewVO.Created(review.getId(), ticketId, ticketId == null ? null : TicketStatus.PENDING, now);
    }

    @Transactional(readOnly = true)
    public PageResult<ReviewVO.PublicReview> listPublic(Long stallDishId, long page, long size) {
        dishes.requireListed(stallDishId);
        var request = new Page<ReviewVO.PublicReview>(page, size);
        var records = reviews.listPublic(request, stallDishId);
        return new PageResult<>(records, request.getTotal(), page, size);
    }

    @Transactional(readOnly = true)
    public PageResult<ReviewVO.MyTicket> listMine(Long studentId, String jti, TicketStatus status, long page, long size) {
        requireStudent(studentId, jti);
        var request = new Page<ReviewVO.TicketRow>(page, size);
        var records = tickets.listMine(request, studentId, status).stream().map(row -> new ReviewVO.MyTicket(
                row.ticketId(), row.reviewId(), row.stallDishId(), row.stallId(), row.canteenId(),
                row.dishName(), row.stallName(), row.canteenName(),
                List.of(json.readValue(row.problemTypes(), ProblemType[].class)), row.status(), row.submittedAt()
        )).toList();
        return new PageResult<>(records, request.getTotal(), page, size);
    }

    private void requireStudent(Long studentId, String jti) {
        var account = scope.requireActiveSession(studentId, jti);
        if (!AccountRole.STUDENT.name().equals(account.getRole())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }
}
