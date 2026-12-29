package com.foodview.feedback.service;

import com.foodview.feedback.mapper.ReviewMapper;
import com.foodview.feedback.vo.ReviewVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReviewSummaryServiceTest {

    private final ReviewMapper reviews = mock(ReviewMapper.class);
    private final ReviewSummaryService summaries = new ReviewSummaryService(reviews);

    @Test
    void emptyPageDoesNotQueryTheDatabase() {
        assertTrue(summaries.summarizeArchives(List.of()).isEmpty());
        verifyNoInteractions(reviews);
    }

    @Test
    void absentReviewsReturnNullRatherThanZeroScores() {
        when(reviews.summarizeArchives(List.of(21L))).thenReturn(List.of());
        assertNull(summaries.summarizeArchive(21L));
    }

    @Test
    void batchBuildsFiveDimensionalScoresWithOneQuery() {
        var ids = List.of(21L, 22L, 23L);
        when(reviews.summarizeArchives(ids)).thenReturn(List.of(
                new ReviewVO.ArchiveScores(21L, score("4.5"), score("3"), score("4"), score("2.5"), score("5")),
                new ReviewVO.ArchiveScores(22L, score("2"), score("4"), score("3"), score("5"), score("1"))));
        var result = summaries.summarizeArchives(ids);
        assertEquals(Set.of(21L, 22L), result.keySet());
        assertEquals(new ReviewVO.Scores(score("4.5"), score("3"), score("4"), score("2.5"), score("5")), result.get(21L));
        assertEquals(new ReviewVO.Scores(score("2"), score("4"), score("3"), score("5"), score("1")), result.get(22L));
        verify(reviews).summarizeArchives(ids);
    }

    private BigDecimal score(String value) {
        return new BigDecimal(value);
    }
}
