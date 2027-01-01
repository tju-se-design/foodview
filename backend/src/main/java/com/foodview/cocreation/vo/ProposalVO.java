package com.foodview.cocreation.vo;

public record ProposalVO(long id, String proposedName, String description, Long expectedStallId,
                         long voteCount, boolean voted) {}
