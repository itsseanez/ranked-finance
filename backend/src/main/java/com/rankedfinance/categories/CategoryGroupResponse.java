package com.rankedfinance.categories;

import java.util.List;

/** A category group (for example Food) with its categories, in display order. */
public record CategoryGroupResponse(
        String key, String name, CategoryKind kind, List<CategoryResponse> categories) {}
