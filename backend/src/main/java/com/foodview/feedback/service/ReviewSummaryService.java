package com.foodview.feedback.service;

import com.foodview.feedback.mapper.ReviewMapper;
import com.foodview.feedback.vo.ReviewVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 普通可见评价的档案级均分。独立于菜品服务，供 P2 响应组装及其他业务域复用。
 */
@Service
@Transactional(readOnly = true)
public class ReviewSummaryService {

    private final ReviewMapper reviews;

    public ReviewSummaryService(ReviewMapper reviews) {
        this.reviews = reviews;
    }

    public ReviewVO.Scores summarizeArchive(Long dishArchiveId) {
        return summarizeArchives(List.of(dishArchiveId)).get(dishArchiveId);
    }

    public Map<Long, ReviewVO.Scores> summarizeArchives(Collection<Long> dishArchiveIds) {
        if (dishArchiveIds.isEmpty()) {
            return Map.of();
        }
        return reviews.summarizeArchives(dishArchiveIds).stream()
                .collect(Collectors.toMap(ReviewVO.ArchiveScores::dishArchiveId, ReviewVO.ArchiveScores::scores));
    }
}
