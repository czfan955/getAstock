package com.get.astock.model;

import java.util.List;
import java.util.Map;

public record SearchResponse(
        int total,
        int page,
        int pageSize,
        int totalPages,
        List<Map<String, Object>> rows,
        List<ColumnInfo> columns,
        SortSpec sort,
        String keyword,
        long elapsedMs,
        String templateId) {
}
