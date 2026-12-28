package com.get.astock.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.get.astock.model.TradingCalendar;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Trading calendar derived from the SSE Composite daily K-line dates, cached in
 * Redis for 30 days. The selectable window is the most recent 30 trading days,
 * which matches the range where Eastmoney exposes historical 5-minute bars.
 */
@Service
public class TradingCalendarService {

    private static final Logger log = LoggerFactory.getLogger(TradingCalendarService.class);
    private static final String KEY = "astock:calendar";
    private static final Duration TTL = Duration.ofDays(30);
    private static final int WINDOW_DAYS = 30;
    private static final int FETCH_DAYS = 55;
    private static final long RETRY_INTERVAL_MS = 30L * 60L * 1000L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final EastMoneyClient client;
    private final TencentQuoteClient tencentClient;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public TradingCalendarService(
            EastMoneyClient client,
            TencentQuoteClient tencentClient,
            StringRedisTemplate redis,
            ObjectMapper mapper) {
        this.client = client;
        this.tencentClient = tencentClient;
        this.redis = redis;
        this.mapper = mapper;
    }

    public TradingCalendar get() {
        String today = LocalDate.now(ZONE).toString();
        long now = System.currentTimeMillis();
        TradingCalendar cached = read();
        if (cached != null
                && today.equals(cached.today())
                && cached.tradingDays() != null
                && cached.tradingDays().size() >= 10
                && (today.equals(cached.latest()) || now - cached.fetchedAt() < RETRY_INTERVAL_MS)) {
            return cached;
        }
        try {
            List<String> all;
            try {
                all = client.fetchTradingDays(FETCH_DAYS);
            } catch (UpstreamException primary) {
                log.warn("东财交易日历接口失败，尝试备用行情源: {}", primary.getMessage());
                all = tencentClient.fetchDailyKline("1.000001", FETCH_DAYS).bars().stream()
                        .map(b -> b.date())
                        .toList();
            }
            if (all.isEmpty()) {
                throw new UpstreamException("交易日历数据为空");
            }
            List<String> window = all.size() > WINDOW_DAYS
                    ? new ArrayList<>(all.subList(all.size() - WINDOW_DAYS, all.size()))
                    : all;
            TradingCalendar fresh = new TradingCalendar(
                    today, window.get(window.size() - 1), List.copyOf(window), now);
            write(fresh);
            return fresh;
        } catch (UpstreamException e) {
            if (cached != null && cached.tradingDays() != null && !cached.tradingDays().isEmpty()) {
                log.warn("交易日历刷新失败，沿用缓存数据: {}", e.getMessage());
                return cached;
            }
            throw e;
        }
    }

    private TradingCalendar read() {
        try {
            String json = redis.opsForValue().get(KEY);
            if (json == null) {
                return null;
            }
            return mapper.readValue(json, TradingCalendar.class);
        } catch (Exception e) {
            return null;
        }
    }

    private void write(TradingCalendar cal) {
        try {
            redis.opsForValue().set(KEY, mapper.writeValueAsString(cal), TTL);
        } catch (Exception e) {
            log.warn("交易日历缓存写入失败: {}", e.getMessage());
        }
    }
}
