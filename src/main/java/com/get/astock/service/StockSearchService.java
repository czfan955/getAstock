package com.get.astock.service;

import com.get.astock.model.ColumnInfo;
import com.get.astock.model.SearchResponse;
import com.get.astock.model.SortSpec;
import com.get.astock.model.Template;
import com.get.astock.web.dto.SearchRequest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Runs a condition screen, applies the template's saved sort globally, then
 * paginates. Sorting happens over all fetched rows so that page 2 continues the
 * same order instead of sorting only the visible page.
 */
@Service
public class StockSearchService {

    private static final Set<Integer> ALLOWED_PAGE_SIZES = Set.of(15, 20, 30, 50);
    private static final int DEFAULT_PAGE_SIZE = 15;
    private static final int MAX_KEYWORD = 1024;

    private static final List<ColumnInfo> FALLBACK_COLUMNS = List.of(
            new ColumnInfo("SERIAL", "序号", "SERIAL", "", "", false, false, ""),
            new ColumnInfo("SECURITY_CODE", "代码", "SECURITY_CODE", "", "", false, false, "String"),
            new ColumnInfo("SECURITY_SHORT_NAME", "名称", "SECURITY_SHORT_NAME", "", "", false, false, "String"),
            new ColumnInfo("NEWEST_PRICE", "最新价", "NEWEST_PRICE", "元", "", true, false, "Double"),
            new ColumnInfo("CHG", "涨跌幅", "CHG", "%", "", true, true, "Double"));

    private final EastMoneyClient client;
    private final TemplateService templateService;

    public StockSearchService(EastMoneyClient client, TemplateService templateService) {
        this.client = client;
        this.templateService = templateService;
    }

    public SearchResponse search(SearchRequest req) {
        String templateId = blankToNull(req.templateId());
        Template template = templateId == null ? null : templateService.find(templateId).orElse(null);
        String keyword = blankToNull(req.keyword());
        if (keyword == null && template != null) {
            keyword = template.keyword();
        }
        if (keyword == null) {
            throw new IllegalArgumentException("请输入选股条件，或先选择左侧模板");
        }
        keyword = keyword.trim();
        if (keyword.length() > MAX_KEYWORD) {
            throw new IllegalArgumentException("选股条件不能超过 " + MAX_KEYWORD + " 个字符");
        }

        int pageSize = req.pageSize() != null && ALLOWED_PAGE_SIZES.contains(req.pageSize())
                ? req.pageSize()
                : DEFAULT_PAGE_SIZE;
        int requestedPage = req.page() == null || req.page() < 1 ? 1 : req.page();

        SortSpec requestedSort = normalizeSort(req.sort());
        if (requestedSort == null && template != null) {
            requestedSort = normalizeSort(template.sort());
        }

        long start = System.nanoTime();
        EastMoneyClient.SearchRaw raw = client.searchCode(keyword);
        List<Map<String, Object>> rows = new ArrayList<>(raw.rows());
        List<ColumnInfo> columns = visibleColumns(raw.columns(), rows);

        SortSpec appliedSort = null;
        if (requestedSort != null && !rows.isEmpty()) {
            String resolvedKey = resolveSortKey(columns, rows, requestedSort);
            if (resolvedKey != null) {
                boolean desc = "desc".equals(requestedSort.order());
                Comparator<Map<String, Object>> comparator =
                        (a, b) -> compareValues(a.get(resolvedKey), b.get(resolvedKey), desc);
                rows.sort(comparator);
                appliedSort = new SortSpec(resolvedKey, requestedSort.indexName(), requestedSort.order());
            }
        }

        // Renumber after sorting so 序号 always reads 1..N across pages.
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).put("SERIAL", String.valueOf(i + 1));
        }

        int total = rows.size();
        int totalPages = Math.max(1, (int) Math.ceil(total / (double) pageSize));
        int page = Math.min(requestedPage, totalPages);
        int from = (page - 1) * pageSize;
        int to = Math.min(from + pageSize, total);
        List<Map<String, Object>> pageRows = from >= total
                ? List.of()
                : new ArrayList<>(rows.subList(from, to));

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        return new SearchResponse(
                total,
                page,
                pageSize,
                totalPages,
                pageRows,
                columns,
                appliedSort,
                keyword,
                elapsedMs,
                template != null ? template.id() : null);
    }

    private List<ColumnInfo> visibleColumns(List<ColumnInfo> columns, List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return columns == null ? List.of() : columns;
        }
        Map<String, Object> sample = rows.get(0);
        List<ColumnInfo> visible = new ArrayList<>();
        if (columns != null) {
            for (ColumnInfo c : columns) {
                if (sample.containsKey(c.key())) {
                    visible.add(c);
                }
            }
        }
        if (visible.isEmpty()) {
            for (ColumnInfo c : FALLBACK_COLUMNS) {
                if (sample.containsKey(c.key())) {
                    visible.add(c);
                }
            }
        }
        return visible;
    }

    private String resolveSortKey(List<ColumnInfo> columns, List<Map<String, Object>> rows, SortSpec sort) {
        Map<String, Object> sample = rows.get(0);
        String key = sort.key();
        if (key != null && sample.containsKey(key)) {
            return key;
        }
        String indexName = sort.indexName();
        if (indexName != null && !indexName.isBlank()) {
            for (ColumnInfo c : columns) {
                if (indexName.equals(c.indexName()) && sample.containsKey(c.key())) {
                    return c.key();
                }
            }
            if (sample.containsKey(indexName)) {
                return indexName;
            }
        }
        return null;
    }

    private static int compareValues(Object a, Object b, boolean desc) {
        boolean emptyA = isEmptyValue(a);
        boolean emptyB = isEmptyValue(b);
        if (emptyA && emptyB) {
            return 0;
        }
        if (emptyA) {
            return 1;
        }
        if (emptyB) {
            return -1;
        }
        Double na = toNumber(a);
        Double nb = toNumber(b);
        if (na != null && nb != null) {
            return desc ? Double.compare(nb, na) : Double.compare(na, nb);
        }
        if (na != null) {
            return -1;
        }
        if (nb != null) {
            return 1;
        }
        String sa = String.valueOf(a);
        String sb = String.valueOf(b);
        int cmp = sa.compareTo(sb);
        return desc ? -cmp : cmp;
    }

    private static boolean isEmptyValue(Object value) {
        if (value == null) {
            return true;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() || "--".equals(s) || "-".equals(s) || "null".equalsIgnoreCase(s);
    }

    private static Double toNumber(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof Boolean) {
            return null;
        }
        String raw = String.valueOf(value).trim();
        if (raw.isEmpty() || "--".equals(raw) || "-".equals(raw) || "null".equalsIgnoreCase(raw)) {
            return null;
        }
        String s = raw.replace(",", "").replace("%", "").replace(" ", "");
        double multiplier = 1;
        if (s.endsWith("万亿")) {
            multiplier = 1e12;
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("亿")) {
            multiplier = 1e8;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("万")) {
            multiplier = 1e4;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("元") || s.endsWith("倍") || s.endsWith("手")
                || s.endsWith("股") || s.endsWith("次") || s.endsWith("只")) {
            s = s.substring(0, s.length() - 1);
        }
        try {
            return Double.parseDouble(s) * multiplier;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static SortSpec normalizeSort(SortSpec sort) {
        if (sort == null) {
            return null;
        }
        String key = sort.key() == null ? "" : sort.key().trim();
        String indexName = sort.indexName() == null ? "" : sort.indexName().trim();
        if (key.isBlank() && indexName.isBlank()) {
            return null;
        }
        if (key.isBlank()) {
            key = indexName;
        }
        if (indexName.isBlank()) {
            indexName = key;
        }
        String order = "asc".equalsIgnoreCase(sort.order() == null ? "" : sort.order().trim()) ? "asc" : "desc";
        return new SortSpec(key, indexName, order);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
