package com.foodview.cocreation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public record ProposalCreateDTO(@NotBlank String proposedName, @NotBlank String description,
                                @Positive Long expectedStallId) {}
