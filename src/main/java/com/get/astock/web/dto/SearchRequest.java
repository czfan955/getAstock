package com.get.astock.web.dto;

import com.get.astock.model.SortSpec;

public record SearchRequest(
        String keyword,
        String templateId,
        Integer page,
        Integer pageSize,
        SortSpec sort) {
}
