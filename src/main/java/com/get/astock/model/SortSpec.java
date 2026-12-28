package com.get.astock.model;

/**
 * Saved sort rule for a template.
 *
 * @param key       concrete row column key (may contain a date suffix)
 * @param indexName stable upstream index name used as fallback when the concrete key
 *                  changes between trading days (e.g. INFLOW_DAY{2026-12-28})
 * @param order     "asc" or "desc"
 */
public record SortSpec(String key, String indexName, String order) {
}
