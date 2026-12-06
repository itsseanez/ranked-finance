package com.rankedfinance.accounts;

import jakarta.validation.constraints.NotBlank;

public record EstimateRequest(@NotBlank String address) {}
