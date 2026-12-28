package com.get.astock.web.dto;

import com.get.astock.model.SortSpec;

public record TemplateRequest(String name, String keyword, SortSpec sort) {
}
