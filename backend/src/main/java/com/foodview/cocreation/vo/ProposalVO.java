package com.foodview.cocreation.vo;

public record ProposalVO(long id, String proposedName, String description, Long expectedStallId,
                         String expectedCanteenName, String expectedStallName, long voteCount, boolean voted) {
    public record Match(long id, String dishName, String category) {}
}
