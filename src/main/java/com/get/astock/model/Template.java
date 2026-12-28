package com.get.astock.model;

public record Template(
        String id,
        String name,
        String keyword,
        SortSpec sort,
        long createdAt,
        long updatedAt) {
}
