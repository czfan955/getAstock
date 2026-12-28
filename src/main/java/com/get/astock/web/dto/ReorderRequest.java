package com.get.astock.web.dto;

import java.util.List;

public record ReorderRequest(List<String> ids) {
}
