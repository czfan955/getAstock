package com.get.astock.model;

public record ColumnInfo(
        String key,
        String title,
        String indexName,
        String unit,
        String dateMsg,
        boolean sortable,
        boolean redGreenAble,
        String dataType) {
}
