package com.get.astock.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.get.astock.model.KlineBar;
import com.get.astock.model.KlineSeries;
import com.get.astock.model.MinuteSeries;
import com.get.astock.model.QuotePoint;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Secondary quote source (Tencent) used only as a fallback when Eastmoney's
 * push2/push2his endpoints throttle the caller or return empty replies.
 * Provides daily K (前复权) and the latest 5 trading days of 1-minute intraday.
 */
@Component
public class TencentQuoteClient {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String REFERER = "https://gu.qq.com/";
    private static final String KLINE_URL = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=";
    private static final String DAY_QUERY_URL = "https://web.ifzq.gtimg.cn/appstock/app/day/query?code=";
    private static final long RAW_DAILY_TTL_MS = 60_000L;

    private final HttpClient http;
    private final ObjectMapper mapper;

    private volatile RawDailyCache rawDailyCache;

    private record RawDailyCache(String key, TreeMap<String, Double> closes, long expiresAt) {
    }

    public TencentQuoteClient(HttpClient http, ObjectMapper mapper) {
        this.http = http;
        this.mapper = mapper;
    }

    public KlineSeries fetchDailyKline(String secid, int lmt) {
        String symbol = toSymbol(secid);
        int n = Math.max(10, Math.min(lmt, 200));
        String url = KLINE_URL + symbol + ",day,,," + n + ",qfq";
        JsonNode root = getJson(url);
        if (root.path("code").asInt(-1) != 0) {
            throw new UpstreamException("备用行情源返回异常");
        }
        JsonNode data = root.path("data").path(symbol);
        JsonNode arr = data.path("qfqday");
        if (!arr.isArray() || arr.isEmpty()) {
            arr = data.path("day");
        }
        if (!arr.isArray() || arr.isEmpty()) {
            throw new UpstreamException("备用行情源未返回日K数据");
        }
        List<KlineBar> bars = new ArrayList<>();
        for (JsonNode item : arr) {
            if (!item.isArray() || item.size() < 6) {
                continue;
            }
            double open = parseDouble(item.get(1).asText(""));
            double close = parseDouble(item.get(2).asText(""));
            double high = parseDouble(item.get(3).asText(""));
            double low = parseDouble(item.get(4).asText(""));
            double volume = parseDouble(item.get(5).asText(""));
            bars.add(new KlineBar(item.get(0).asText(""), open, close, high, low, volume, 0, 0));
        }
        if (bars.isEmpty()) {
            throw new UpstreamException("备用行情源未返回日K数据");
        }
        bars.sort(Comparator.comparing(KlineBar::date));
        List<KlineBar> withPct = new ArrayList<>(bars.size());
        for (int i = 0; i < bars.size(); i++) {
            KlineBar b = bars.get(i);
            double pct = 0;
            if (i > 0) {
                double prev = bars.get(i - 1).close();
                if (prev > 0) {
                    pct = Math.round((b.close() / prev - 1) * 10000.0) / 100.0;
                }
            }
            withPct.add(new KlineBar(b.date(), b.open(), b.close(), b.high(), b.low(), b.volume(), b.amount(), pct));
        }
        if (withPct.size() > n) {
            withPct = new ArrayList<>(withPct.subList(withPct.size() - n, withPct.size()));
        }
        JsonNode qt = data.path("qt").path(symbol);
        String name = qt.isArray() && qt.size() > 1 ? qt.get(1).asText("") : "";
        double preClose = qt.isArray() && qt.size() > 4 ? parseDouble(qt.get(4).asText("")) : 0;
        return new KlineSeries(secid, name, preClose, withPct);
    }

    /**
     * Latest 5 trading days of 1-minute intraday data, keyed by yyyy-MM-dd. Only
     * sessions 09:30-11:30 and 13:00-15:00 are kept.
     */
    public Map<String, MinuteSeries> fetchRecentTrends(String secid) {
        String symbol = toSymbol(secid);
        JsonNode root = getJson(DAY_QUERY_URL + symbol);
        if (root.path("code").asInt(-1) != 0) {
            throw new UpstreamException("备用行情源返回异常");
        }
        JsonNode days = root.path("data").path(symbol).path("data");
        if (!days.isArray() || days.isEmpty()) {
            throw new UpstreamException("备用行情源未返回分时数据");
        }
        TreeMap<String, Double> rawCloses = rawDailyCloses(secid, symbol);
        // sort days ascending by date
        List<JsonNode> sorted = new ArrayList<>();
        for (JsonNode d : days) {
            sorted.add(d);
        }
        sorted.sort(Comparator.comparing(d -> d.path("date").asText("")));
        Map<String, MinuteSeries> result = new LinkedHashMap<>();
        for (JsonNode day : sorted) {
            String rawDate = day.path("date").asText("");
            if (rawDate.length() != 8) {
                continue;
            }
            String date = rawDate.substring(0, 4) + "-" + rawDate.substring(4, 6) + "-" + rawDate.substring(6, 8);
            List<QuotePoint> points = new ArrayList<>();
            double prevCumVolume = 0;
            double prevCumAmount = 0;
            for (JsonNode lineNode : day.path("data")) {
                String[] f = lineNode.asText("").split(" ");
                if (f.length < 4) {
                    continue;
                }
                String hhmm = f[0];
                if (hhmm.length() < 4) {
                    continue;
                }
                String time = hhmm.substring(0, 2) + ":" + hhmm.substring(2, 4);
                boolean inSession = (time.compareTo("09:30") >= 0 && time.compareTo("11:30") <= 0)
                        || (time.compareTo("13:00") >= 0 && time.compareTo("15:00") <= 0);
                if (!inSession) {
                    continue;
                }
                double price = parseDouble(f[1]);
                double cumVolume = parseDouble(f[2]);
                double cumAmount = parseDouble(f[3]);
                double volume = Math.max(0, cumVolume - prevCumVolume);
                double amount = Math.max(0, cumAmount - prevCumAmount);
                prevCumVolume = cumVolume;
                prevCumAmount = cumAmount;
                double avg = cumVolume > 0 ? cumAmount / (cumVolume * 100.0) : price;
                points.add(new QuotePoint(time, price, round4(avg), volume, amount));
            }
            if (points.isEmpty()) {
                continue;
            }
            Double prevClose = null;
            Map.Entry<String, Double> lower = rawCloses.lowerEntry(date);
            if (lower != null) {
                prevClose = lower.getValue();
            }
            double pre = prevClose == null ? 0 : prevClose;
            result.put(date, new MinuteSeries(date, "1m", pre, true, null, points));
        }
        if (result.isEmpty()) {
            throw new UpstreamException("备用行情源未返回分时数据");
        }
        return result;
    }

    private TreeMap<String, Double> rawDailyCloses(String secid, String symbol) {
        long now = System.currentTimeMillis();
        RawDailyCache cached = rawDailyCache;
        if (cached != null && cached.key().equals(symbol) && cached.expiresAt() > now) {
            return cached.closes();
        }
        TreeMap<String, Double> closes = new TreeMap<>();
        try {
            JsonNode root = getJson(KLINE_URL + symbol + ",day,,,40,");
            JsonNode arr = root.path("data").path(symbol).path("day");
            if (arr.isArray()) {
                for (JsonNode item : arr) {
                    if (item.isArray() && item.size() >= 3) {
                        closes.put(item.get(0).asText(""), parseDouble(item.get(2).asText("")));
                    }
                }
            }
        } catch (Exception ignored) {
            // pre-close will fall back to 0 (chart centers on first price)
        }
        rawDailyCache = new RawDailyCache(symbol, closes, now + RAW_DAILY_TTL_MS);
        return closes;
    }

    private JsonNode getJson(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", UA)
                    .header("Referer", REFERER)
                    .header("Accept", "application/json, text/plain, */*")
                    .GET()
                    .build();
            HttpResponse<String> response =
                    http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new UpstreamException("备用行情源返回 HTTP " + response.statusCode());
            }
            return mapper.readTree(response.body());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new UpstreamException("备用行情源调用失败：" + e.getMessage(), e);
        }
    }

    private static String toSymbol(String secid) {
        String[] parts = secid.split("\\.", 2);
        String market = parts.length > 0 ? parts[0] : "0";
        String code = parts.length > 1 ? parts[1] : secid;
        if ("1".equals(market)) {
            return "sh" + code;
        }
        if (code.startsWith("4") || code.startsWith("8") || code.startsWith("9")) {
            return "bj" + code;
        }
        return "sz" + code;
    }

    private static double parseDouble(String s) {
        if (s == null) {
            return 0;
        }
        String t = s.trim();
        if (t.isEmpty() || "--".equals(t)) {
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
}
