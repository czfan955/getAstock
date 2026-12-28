package com.get.astock.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.get.astock.model.ColumnInfo;
import com.get.astock.model.KlineBar;
import com.get.astock.model.KlineSeries;
import com.get.astock.model.MinuteSeries;
import com.get.astock.model.QuotePoint;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Thin HTTP client for Eastmoney's public web quote endpoints and the xuangu
 * condition screening endpoint. These are undocumented web APIs, so failures are
 * surfaced as {@link UpstreamException} instead of leaking raw IO details.
 */
@Component
public class EastMoneyClient {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String SEARCH_URL =
            "https://np-tjxg-g.eastmoney.com/api/smart-tag/stock/v3/pw/search-code";
    private static final List<String> PUSH2HIS_HOSTS = List.of(
            "https://push2his.eastmoney.com",
            "https://1.push2his.eastmoney.com",
            "https://82.push2his.eastmoney.com");
    private static final List<String> PUSH2_HOSTS = List.of(
            "https://push2.eastmoney.com",
            "https://1.push2.eastmoney.com",
            "https://82.push2.eastmoney.com");
    private static final List<String> PUSH2_DELAY_HOSTS = List.of("https://push2delay.eastmoney.com");
    private static final String UT = "fa5fd1943c7b386f172d6893dbfba10b";

    private static final int FETCH_PAGE_SIZE = 500;
    private static final int MAX_ROWS = 1000;
    private static final int TREND_NDAYS = 5;

    private static final Set<String> HIDDEN_COLUMN_BASE_KEYS =
            Set.of("MARKET_SHORT_NAME", "MARKET_NUM", "IN_OPTIONAL", "ZS");

    private final HttpClient http;
    private final ObjectMapper mapper;
    private final String fingerprint;

    public EastMoneyClient(HttpClient http, ObjectMapper mapper) {
        this.http = http;
        this.mapper = mapper;
        this.fingerprint = randomHex(32);
    }

    public record SearchRaw(int total, List<Map<String, Object>> rows, List<ColumnInfo> columns) {
    }

    // ------------------------------------------------------------------ search

    public SearchRaw searchCode(String keyword) {
        List<Map<String, Object>> allRows = new ArrayList<>();
        List<ColumnInfo> columns = List.of();
        int total = 0;
        int pageNo = 1;
        while (true) {
            JsonNode root = postSearch(keyword, pageNo, FETCH_PAGE_SIZE);
            String code = root.path("code").asText("");
            if (!"100".equals(code)) {
                String msg = root.path("msg").asText("");
                if (msg.isBlank()) {
                    msg = "选股接口返回异常（code=" + code + "）";
                }
                throw new UpstreamException(msg);
            }
            JsonNode result = root.path("data").path("result");
            if (result.isMissingNode() || result.isNull()) {
                break;
            }
            total = result.path("total").asInt(0);
            if (pageNo == 1) {
                columns = parseColumns(result.path("columns"));
            }
            JsonNode dataList = result.path("dataList");
            if (dataList.isArray()) {
                for (JsonNode row : dataList) {
                    allRows.add(toRowMap(row));
                }
            }
            if (dataList.size() == 0 || allRows.size() >= total || allRows.size() >= MAX_ROWS) {
                break;
            }
            pageNo++;
        }
        return new SearchRaw(total, allRows, columns);
    }

    private JsonNode postSearch(String keyword, int pageNo, int pageSize) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("needAmbiguousSuggest", true);
            body.put("pageSize", pageSize);
            body.put("pageNo", pageNo);
            body.put("fingerprint", fingerprint);
            body.put("matchWord", "");
            body.put("shareToGuba", false);
            body.put("timestamp", String.valueOf(System.currentTimeMillis() * 1000L));
            body.put("removedConditionIdList", List.of());
            body.put("allCode", true);
            body.put("ownSelectAll", false);
            body.put("needCorrect", true);
            body.put("client", "WEB");
            body.put("product", "");
            body.put("needShowStockNum", false);
            body.put("biz", "web_ai_select_stocks");
            body.put("gids", List.of());
            body.put("dxInfoNew", List.of());
            body.put("keyWordNew", keyword);
            String payload = mapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder(URI.create(SEARCH_URL))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", UA)
                    .header("Referer", "https://xuangu.eastmoney.com/")
                    .header("Origin", "https://xuangu.eastmoney.com")
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response =
                    http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new UpstreamException("选股接口返回 HTTP " + response.statusCode());
            }
            return mapper.readTree(response.body());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new UpstreamException("调用选股接口失败：" + e.getMessage(), e);
        }
    }

    private List<ColumnInfo> parseColumns(JsonNode cols) {
        List<ColumnInfo> list = new ArrayList<>();
        if (cols == null || !cols.isArray()) {
            return list;
        }
        for (JsonNode c : cols) {
            if (c.path("hiddenNeed").asBoolean(false)) {
                continue;
            }
            String key = text(c, "key");
            if (key == null || key.isBlank()) {
                continue;
            }
            String baseKey = baseKey(key);
            if (HIDDEN_COLUMN_BASE_KEYS.contains(baseKey) || baseKey.startsWith("IFSTSTOCK")) {
                continue;
            }
            String title = text(c, "title");
            String indexName = text(c, "indexName");
            list.add(new ColumnInfo(
                    key,
                    title == null || title.isBlank() ? key : title,
                    indexName == null || indexName.isBlank() ? baseKey : indexName,
                    nullToEmpty(text(c, "unit")),
                    nullToEmpty(text(c, "dateMsg")),
                    c.path("sortable").asBoolean(false),
                    c.path("redGreenAble").asBoolean(false),
                    nullToEmpty(text(c, "dataType"))));
        }
        return list;
    }

    private Map<String, Object> toRowMap(JsonNode row) {
        Map<String, Object> map = new LinkedHashMap<>();
        row.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            if (value == null || value.isNull() || value.isMissingNode()) {
                map.put(entry.getKey(), null);
            } else if (value.isBoolean()) {
                map.put(entry.getKey(), value.asBoolean());
            } else if (value.isIntegralNumber()) {
                map.put(entry.getKey(), value.asLong());
            } else if (value.isFloatingPointNumber()) {
                map.put(entry.getKey(), value.asDouble());
            } else if (value.isTextual()) {
                map.put(entry.getKey(), value.asText());
            } else {
                map.put(entry.getKey(), value.toString());
            }
        });
        return map;
    }

    // ------------------------------------------------------------------ quotes

    /**
     * Recent intraday minute series for up to 5 trading days, keyed by yyyy-MM-dd.
     */
    public Map<String, MinuteSeries> fetchRecentTrends(String secid, int ndays) {
        String query = "/api/qt/stock/trends2/get?fields1=f1,f2,f3,f4,f5,f6,f7,f8,f9,f10,f11,f12,f13,f14,f17"
                + "&fields2=f51,f52,f53,f54,f55,f56,f57,f58&mpi=1000&ut=" + UT
                + "&secid=" + enc(secid) + "&ndays=" + ndays + "&iscr=0&iscca=0";
        JsonNode root = trendsWithFallback(query);
        JsonNode data = root.path("data");
        Map<String, MinuteSeries> result = new LinkedHashMap<>();
        if (data.isMissingNode() || data.isNull()) {
            return result;
        }
        double fallbackPreClose = data.path("preClose").asDouble(0);
        Map<String, Double> preCloseByDate = new HashMap<>();
        for (JsonNode hp : data.path("hisPrePrices")) {
            long d = hp.path("date").asLong(0);
            double p = hp.path("prePrice").asDouble(0);
            if (d > 10000000L && p > 0) {
                String ds = String.valueOf(d);
                String formatted = ds.substring(0, 4) + "-" + ds.substring(4, 6) + "-" + ds.substring(6, 8);
                preCloseByDate.put(formatted, p);
            }
        }
        Map<String, List<QuotePoint>> grouped = new LinkedHashMap<>();
        for (JsonNode node : data.path("trends")) {
            String[] f = node.asText("").split(",");
            if (f.length < 8) {
                continue;
            }
            String[] dt = f[0].split(" ");
            if (dt.length < 2) {
                continue;
            }
            QuotePoint point = new QuotePoint(
                    dt[1], parseDouble(f[2]), parseDouble(f[7]), parseDouble(f[5]), parseDouble(f[6]));
            grouped.computeIfAbsent(dt[0], k -> new ArrayList<>()).add(point);
        }
        for (Map.Entry<String, List<QuotePoint>> e : grouped.entrySet()) {
            String date = e.getKey();
            double preClose = preCloseByDate.getOrDefault(date, fallbackPreClose);
            List<QuotePoint> fixed = normalizeAvg(e.getValue());
            result.put(date, new MinuteSeries(date, "1m", preClose, true, null, fixed));
        }
        return result;
    }

    /**
     * Historical 5-minute bars for a single trading day (available for roughly the
     * last 30 trading days upstream). Returns null when no data exists.
     */
    public MinuteSeries fetch5MinSeries(String secid, String date) {
        String ymd = date.replace("-", "");
        String query = "/api/qt/stock/kline/get?secid=" + enc(secid)
                + "&fields1=f1,f2,f3,f4,f5,f6&fields2=f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61"
                + "&klt=5&fqt=1&beg=" + ymd + "&end=" + ymd + "&lmt=300&ut=" + UT;
        JsonNode root = getFromHosts(PUSH2HIS_HOSTS, query);
        JsonNode data = root.path("data");
        if (data.isMissingNode() || data.isNull()) {
            return null;
        }
        JsonNode klines = data.path("klines");
        if (!klines.isArray() || klines.isEmpty()) {
            return null;
        }
        double preClose = data.path("preKPrice").asDouble(0);
        List<QuotePoint> points = new ArrayList<>();
        double cumAmount = 0;
        double cumVolume = 0;
        for (JsonNode k : klines) {
            String[] f = k.asText("").split(",");
            if (f.length < 7) {
                continue;
            }
            String[] dt = f[0].split(" ");
            String time = dt.length > 1 ? dt[1] : f[0];
            double close = parseDouble(f[2]);
            double volume = parseDouble(f[5]);
            double amount = parseDouble(f[6]);
            cumAmount += amount;
            cumVolume += volume;
            double avg = cumVolume > 0 ? cumAmount / (cumVolume * 100.0) : close;
            points.add(new QuotePoint(time, close, round4(avg), volume, amount));
        }
        if (points.isEmpty()) {
            return null;
        }
        return new MinuteSeries(date, "5m", preClose, true, null, points);
    }

    public KlineSeries fetchDailyKline(String secid, int lmt) {
        int n = Math.max(10, Math.min(lmt, 200));
        String query = "/api/qt/stock/kline/get?secid=" + enc(secid)
                + "&fields1=f1,f2,f3,f4,f5,f6&fields2=f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61"
                + "&klt=101&fqt=1&end=20500101&lmt=" + n + "&ut=" + UT;
        JsonNode root = getFromHosts(PUSH2HIS_HOSTS, query);
        JsonNode data = root.path("data");
        if (data.isMissingNode() || data.isNull()) {
            throw new UpstreamException("未找到该股票的日K数据");
        }
        List<KlineBar> bars = new ArrayList<>();
        for (JsonNode k : data.path("klines")) {
            String[] f = k.asText("").split(",");
            if (f.length < 9) {
                continue;
            }
            bars.add(new KlineBar(
                    f[0],
                    parseDouble(f[1]),
                    parseDouble(f[2]),
                    parseDouble(f[3]),
                    parseDouble(f[4]),
                    parseDouble(f[5]),
                    parseDouble(f[6]),
                    parseDouble(f[8])));
        }
        return new KlineSeries(secid, data.path("name").asText(""), data.path("preKPrice").asDouble(0), bars);
    }

    public List<String> fetchTradingDays(int lmt) {
        String query = "/api/qt/stock/kline/get?secid=1.000001"
                + "&fields1=f1,f2,f3,f4,f5,f6&fields2=f51,f52,f53&klt=101&fqt=1&end=20500101&lmt=" + lmt;
        JsonNode root = getFromHosts(PUSH2HIS_HOSTS, query);
        List<String> days = new ArrayList<>();
        for (JsonNode k : root.path("data").path("klines")) {
            String line = k.asText("");
            int comma = line.indexOf(',');
            String day = comma > 0 ? line.substring(0, comma) : line;
            if (!day.isBlank()) {
                days.add(day);
            }
        }
        return days;
    }

    public int trendNdays() {
        return TREND_NDAYS;
    }

    // ----------------------------------------------------------------- helpers

    private JsonNode trendsWithFallback(String query) {
        try {
            return getFromHosts(PUSH2HIS_HOSTS, query);
        } catch (UpstreamException first) {
            try {
                return getFromHosts(PUSH2_HOSTS, query);
            } catch (UpstreamException second) {
                return getFromHosts(PUSH2_DELAY_HOSTS, query);
            }
        }
    }

    /**
     * Tries the primary host first, then numbered mirror clusters. Eastmoney throttles
     * single push2/push2his clusters independently, so a mirror often serves data while
     * the default host returns an empty reply.
     */
    private JsonNode getFromHosts(List<String> hosts, String pathAndQuery) {
        UpstreamException firstError = null;
        for (String host : hosts) {
            try {
                return getJson(host, pathAndQuery);
            } catch (UpstreamException e) {
                if (firstError == null) {
                    firstError = e;
                }
            }
        }
        throw firstError != null ? firstError : new UpstreamException("行情接口调用失败");
    }

    private JsonNode getJson(String base, String pathAndQuery) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + pathAndQuery))
                    .timeout(Duration.ofSeconds(12))
                    .header("User-Agent", UA)
                    .header("Referer", "https://quote.eastmoney.com/")
                    .header("Accept", "application/json, text/plain, */*")
                    .GET()
                    .build();
            HttpResponse<String> response =
                    http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new UpstreamException("行情接口返回 HTTP " + response.statusCode());
            }
            JsonNode root = mapper.readTree(response.body());
            int rc = root.path("rc").asInt(0);
            if (rc != 0) {
                throw new UpstreamException("行情接口返回异常（rc=" + rc + "）");
            }
            return root;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new UpstreamException("行情接口调用失败：" + e.getMessage(), e);
        }
    }

    private List<QuotePoint> normalizeAvg(List<QuotePoint> points) {
        List<QuotePoint> result = new ArrayList<>(points.size());
        double cumAmount = 0;
        double cumVolume = 0;
        for (QuotePoint p : points) {
            cumAmount += p.amount();
            cumVolume += p.volume();
            double avg = p.avg();
            if (avg <= 0) {
                avg = cumVolume > 0 ? cumAmount / (cumVolume * 100.0) : p.price();
            }
            result.add(new QuotePoint(p.time(), p.price(), round4(avg), p.volume(), p.amount()));
        }
        return result;
    }

    private static String baseKey(String key) {
        int idx = key.indexOf('{');
        return idx >= 0 ? key.substring(0, idx) : key;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static double parseDouble(String s) {
        if (s == null) {
            return 0;
        }
        String t = s.trim();
        if (t.isEmpty() || "--".equals(t) || "-".equals(t)) {
            return 0;
        }
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String randomHex(int len) {
        byte[] bytes = new byte[len / 2];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(len);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
