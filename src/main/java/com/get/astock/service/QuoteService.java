package com.get.astock.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.get.astock.model.KlineBar;
import com.get.astock.model.KlineSeries;
import com.get.astock.model.MinuteSeries;
import com.get.astock.model.TradingCalendar;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Intraday / daily K-line access with Redis caching for immutable historical
 * intraday data (30-day TTL).
 */
@Service
public class QuoteService {

    private static final Logger log = LoggerFactory.getLogger(QuoteService.class);
    private static final String MINUTE_KEY_PREFIX = "astock:minute:";
    private static final Duration TTL = Duration.ofDays(30);
    private static final Pattern SECID = Pattern.compile("^\\d{1,3}\\.[A-Za-z0-9]{2,12}$");

    private static final long RECENT_TRENDS_TTL_MS = 20_000L;
    private static final long RECENT_TRENDS_FAILURE_TTL_MS = 15_000L;

    private final EastMoneyClient client;
    private final TencentQuoteClient tencentClient;
    private final TradingCalendarService calendarService;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    /** Short-lived in-memory cache so one hover (latest + selected + next day) hits trends2 once. */
    private final Map<String, RecentTrendsEntry> recentTrendsCache = new ConcurrentHashMap<>();
    private final Map<String, Timed<MinuteSeries>> latestMinuteCache = new ConcurrentHashMap<>();
    private final Map<String, Timed<KlineSeries>> klineCache = new ConcurrentHashMap<>();

    private record RecentTrendsEntry(Map<String, MinuteSeries> data, long expiresAt) {
    }

    private record Timed<T>(T value, long expiresAt) {
    }

    public QuoteService(
            EastMoneyClient client,
            TencentQuoteClient tencentClient,
            TradingCalendarService calendarService,
            StringRedisTemplate redis,
            ObjectMapper mapper) {
        this.client = client;
        this.tencentClient = tencentClient;
        this.calendarService = calendarService;
        this.redis = redis;
        this.mapper = mapper;
    }

    public MinuteSeries minute(String secid, String date) {
        String cleanSecid = requireSecid(secid);
        TradingCalendar calendar = calendarService.get();
        String target;
        if (date == null || date.isBlank()) {
            target = calendar.latest();
        } else {
            target = normalizeDate(date);
        }
        if (target.compareTo(calendar.today()) > 0) {
            return new MinuteSeries(target, null, 0, false, "所选日期尚未到来", List.of());
        }
        boolean isLatest = target.equals(calendar.latest());
        String cacheKey = MINUTE_KEY_PREFIX + cleanSecid + ":" + target;
        if (isLatest) {
            Timed<MinuteSeries> hot = latestMinuteCache.get(cacheKey);
            if (hot != null && hot.expiresAt() > System.currentTimeMillis()) {
                return hot.value();
            }
        } else {
            MinuteSeries cached = readCache(cacheKey);
            if (cached != null) {
                return cached;
            }
        }
        MinuteSeries series = loadSeries(cleanSecid, target, calendar);
        if (series.available()) {
            if (isLatest) {
                if (latestMinuteCache.size() > 300) {
                    latestMinuteCache.clear();
                }
                latestMinuteCache.put(cacheKey, new Timed<>(series, System.currentTimeMillis() + 8_000L));
            } else {
                writeCache(cacheKey, series);
            }
        }
        return series;
    }

    public KlineSeries kline(String secid, int lmt) {
        String cleanSecid = requireSecid(secid);
        int clamped = Math.max(10, Math.min(lmt, 200));
        String key = cleanSecid + "|" + clamped;
        Timed<KlineSeries> hot = klineCache.get(key);
        if (hot != null && hot.expiresAt() > System.currentTimeMillis()) {
            return hot.value();
        }
        KlineSeries series;
        try {
            series = client.fetchDailyKline(cleanSecid, clamped);
        } catch (UpstreamException primary) {
            log.warn("东财日K接口失败，尝试备用行情源: {}", primary.getMessage());
            series = tencentClient.fetchDailyKline(cleanSecid, clamped);
        }
        if (klineCache.size() > 300) {
            klineCache.clear();
        }
        klineCache.put(key, new Timed<>(series, System.currentTimeMillis() + 30_000L));
        return series;
    }

    private MinuteSeries loadSeries(String secid, String target, TradingCalendar calendar) {
        List<String> days = calendar.tradingDays();
        int idx = days.indexOf(target);
        boolean withinMinuteWindow = idx >= 0 && idx >= days.size() - client.trendNdays();

        if (withinMinuteWindow) {
            Map<String, MinuteSeries> recent = fetchRecentTrendsCached(secid);
            MinuteSeries hit = recent.get(target);
            if (hit != null && !hit.points().isEmpty()) {
                double preClose = hit.preClose();
                if (preClose <= 0) {
                    preClose = resolvePrevClose(secid, target);
                }
                return new MinuteSeries(target, hit.granularity(), preClose, true, null, hit.points());
            }
        }

        try {
            MinuteSeries fiveMin = client.fetch5MinSeries(secid, target);
            if (fiveMin != null && !fiveMin.points().isEmpty()) {
                double preClose = fiveMin.preClose();
                if (preClose <= 0) {
                    preClose = resolvePrevClose(secid, target);
                }
                return new MinuteSeries(target, fiveMin.granularity(), preClose, true, null, fiveMin.points());
            }
        } catch (UpstreamException e) {
            log.warn("5 分钟 K 线接口失败: {}", e.getMessage());
        }

        return new MinuteSeries(target, null, 0, false, "该日期暂无历史分时数据（仅支持近 30 个交易日）", List.of());
    }

    /**
     * Fetches recent 5-day minute trends with a short in-memory cache and per-security
     * coalescing: parallel hover requests for latest / chosen / next day share one call.
     * On upstream failure an empty map is cached briefly so the 5-minute fallback is used
     * without hammering a rate-limited endpoint.
     */
    private Map<String, MinuteSeries> fetchRecentTrendsCached(String secid) {
        RecentTrendsEntry cached = recentTrendsCache.get(secid);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expiresAt() > now) {
            return cached.data();
        }
        synchronized (secid.intern()) {
            cached = recentTrendsCache.get(secid);
            now = System.currentTimeMillis();
            if (cached != null && cached.expiresAt() > now) {
                return cached.data();
            }
            Map<String, MinuteSeries> data;
            long ttl;
            try {
                data = client.fetchRecentTrends(secid, client.trendNdays());
                if (data.isEmpty()) {
                    data = tencentClient.fetchRecentTrends(secid);
                }
                ttl = RECENT_TRENDS_TTL_MS;
            } catch (UpstreamException primary) {
                try {
                    log.warn("东财分时接口失败，尝试备用行情源: {}", primary.getMessage());
                    data = tencentClient.fetchRecentTrends(secid);
                    ttl = RECENT_TRENDS_TTL_MS;
                } catch (Exception secondary) {
                    log.warn("分时备用行情源也失败，暂用 5 分钟 K 线兜底: {}", secondary.getMessage());
                    data = Map.of();
                    ttl = RECENT_TRENDS_FAILURE_TTL_MS;
                }
            }
            if (recentTrendsCache.size() > 400) {
                recentTrendsCache.clear();
            }
            recentTrendsCache.put(secid, new RecentTrendsEntry(data, System.currentTimeMillis() + ttl));
            return data;
        }
    }

    private double resolvePrevClose(String secid, String target) {
        try {
            KlineSeries daily = client.fetchDailyKline(secid, 120);
            List<KlineBar> bars = daily.bars();
            for (int i = 1; i < bars.size(); i++) {
                if (bars.get(i).date().equals(target)) {
                    return bars.get(i - 1).close();
                }
            }
        } catch (Exception e) {
            log.warn("解析前收盘价失败: {}", e.getMessage());
        }
        return 0;
    }

    private MinuteSeries readCache(String key) {
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                return null;
            }
            return mapper.readValue(json, MinuteSeries.class);
        } catch (Exception e) {
            return null;
        }
    }

    private void writeCache(String key, MinuteSeries series) {
        try {
            redis.opsForValue().set(key, mapper.writeValueAsString(series), TTL);
        } catch (Exception e) {
            log.warn("历史分时缓存写入失败: {}", e.getMessage());
        }
    }

    private static String requireSecid(String secid) {
        if (secid == null || !SECID.matcher(secid).matches()) {
            throw new IllegalArgumentException("证券代码格式不正确");
        }
        return secid;
    }

    private static String normalizeDate(String date) {
        try {
            return LocalDate.parse(date.trim()).toString();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("日期格式应为 yyyy-MM-dd");
        }
    }
}
