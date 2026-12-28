package com.get.astock.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.get.astock.model.SortSpec;
import com.get.astock.model.Template;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Template storage backed by Redis with a 30-day TTL (sliding on read/write).
 */
@Service
public class TemplateService {

    public static final Duration TTL = Duration.ofDays(30);
    private static final String KEY = "astock:templates";
    private static final int MAX_NAME = 32;
    private static final int MAX_KEYWORD = 1024;

    private static final String ORIGINAL_KEYWORD = """
            20261224，涨跌幅-3-7，成交额大于2亿，流通市值20～200 亿，换手率1-20，量比0.8-5，振幅5-10，主力净额 ÷ 成交额大于2%，主力净额 ÷ 流通市值<20亿大于0.2%，主力净额 > 0，不炸板，收盘价小于50，主板非ST，
            20261224近5日主力净额加起来大于0，
            20261224近5日净成占比加起来大于0，
            20261225涨跌幅""";

    private static final long SEED_TIME = 1798425600000L;

    private static final List<Template> DEFAULTS = List.of(
            new Template(
                    "tpl-original",
                    "原页面·主力回封",
                    ORIGINAL_KEYWORD,
                    new SortSpec("CHG", "CHG", "desc"),
                    SEED_TIME,
                    SEED_TIME),
            new Template(
                    "tpl-strong",
                    "放量强势",
                    "涨跌幅大于3，成交额大于3亿，换手率大于3，主板非ST",
                    new SortSpec("CHG", "CHG", "desc"),
                    SEED_TIME,
                    SEED_TIME),
            new Template(
                    "tpl-mainforce",
                    "主力净流入",
                    "主力净额>1亿，涨跌幅大于0，成交额大于5亿，主板非ST",
                    new SortSpec("INFLOW_DAY", "INFLOW_DAY", "desc"),
                    SEED_TIME,
                    SEED_TIME),
            new Template(
                    "tpl-dip",
                    "低吸回踩",
                    "涨跌幅-3-1，换手率1-5，成交额大于2亿，主力净额>0，主板非ST",
                    new SortSpec("TURNOVER_RATE", "TURNOVER_RATE", "asc"),
                    SEED_TIME,
                    SEED_TIME),
            new Template(
                    "tpl-smallcap",
                    "小市值活跃",
                    "流通市值20～100亿，换手率3-15，涨跌幅大于2，成交额大于2亿，主板非ST",
                    new SortSpec("CIRCULATION_MARKET_VALUE", "CIRCULATION_MARKET_VALUE", "asc"),
                    SEED_TIME,
                    SEED_TIME));

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public TemplateService(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    public synchronized List<Template> list() {
        return readOrSeed();
    }

    public synchronized Optional<Template> find(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return readOrSeed().stream().filter(t -> t.id().equals(id)).findFirst();
    }

    public synchronized Template create(String name, String keyword, SortSpec sort) {
        String cleanName = requireName(name);
        String cleanKeyword = requireKeyword(keyword);
        List<Template> templates = readOrSeed();
        ensureNameAvailable(templates, cleanName, null);
        long now = System.currentTimeMillis();
        Template created = new Template(
                "tpl-" + randomHex(8), cleanName, cleanKeyword, normalizeSort(sort), now, now);
        templates.add(created);
        save(templates);
        return created;
    }

    public synchronized Template update(String id, String name, String keyword, SortSpec sort) {
        List<Template> templates = readOrSeed();
        Template existing = templates.stream()
                .filter(t -> t.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("模板不存在或已被删除"));
        String cleanName = name == null ? existing.name() : requireName(name);
        String cleanKeyword = keyword == null ? existing.keyword() : requireKeyword(keyword);
        ensureNameAvailable(templates, cleanName, id);
        SortSpec cleanSort = sort == null ? existing.sort() : normalizeSort(sort);
        Template updated = new Template(
                existing.id(), cleanName, cleanKeyword, cleanSort, existing.createdAt(), System.currentTimeMillis());
        List<Template> next = new ArrayList<>(templates.size());
        for (Template t : templates) {
            next.add(t.id().equals(id) ? updated : t);
        }
        save(next);
        return updated;
    }

    public synchronized Template saveSort(String id, SortSpec sort) {
        SortSpec clean = normalizeSort(sort);
        if (clean == null) {
            throw new IllegalArgumentException("排序字段不能为空");
        }
        return update(id, null, null, clean);
    }

    public synchronized void delete(String id) {
        List<Template> templates = readOrSeed();
        boolean removed = templates.removeIf(t -> t.id().equals(id));
        if (!removed) {
            throw new NoSuchElementException("模板不存在或已被删除");
        }
        save(templates);
    }

    public synchronized List<Template> reorder(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("模板顺序列表不能为空");
        }
        List<Template> templates = readOrSeed();
        Map<String, Template> byId = new LinkedHashMap<>();
        for (Template t : templates) {
            byId.put(t.id(), t);
        }
        List<Template> ordered = new ArrayList<>(templates.size());
        for (String id : ids) {
            Template t = byId.remove(id);
            if (t != null) {
                ordered.add(t);
            }
        }
        ordered.addAll(byId.values());
        save(ordered);
        return ordered;
    }

    // ------------------------------------------------------------------ storage

    private List<Template> readOrSeed() {
        List<Template> existing = read();
        if (existing != null) {
            return existing;
        }
        List<Template> seeded = new ArrayList<>(DEFAULTS);
        save(seeded);
        return seeded;
    }

    private List<Template> read() {
        String json = redis.opsForValue().get(KEY);
        if (json == null) {
            return null;
        }
        try {
            List<Template> list = mapper.readValue(json, new TypeReference<List<Template>>() {
            });
            redis.expire(KEY, TTL);
            return new ArrayList<>(list);
        } catch (Exception e) {
            return null;
        }
    }

    private void save(List<Template> templates) {
        try {
            redis.opsForValue().set(KEY, mapper.writeValueAsString(templates), TTL);
        } catch (Exception e) {
            throw new IllegalStateException("模板保存失败：" + e.getMessage(), e);
        }
    }

    // ---------------------------------------------------------------- validation

    private String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("模板名称不能为空");
        }
        String clean = name.trim();
        if (clean.length() > MAX_NAME) {
            throw new IllegalArgumentException("模板名称不能超过 " + MAX_NAME + " 个字符");
        }
        return clean;
    }

    private String requireKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            throw new IllegalArgumentException("选股条件不能为空");
        }
        String clean = keyword.trim();
        if (clean.length() > MAX_KEYWORD) {
            throw new IllegalArgumentException("选股条件不能超过 " + MAX_KEYWORD + " 个字符");
        }
        return clean;
    }

    private void ensureNameAvailable(List<Template> templates, String name, String selfId) {
        boolean clash = templates.stream()
                .anyMatch(t -> t.name().equalsIgnoreCase(name) && !t.id().equals(selfId));
        if (clash) {
            throw new IllegalArgumentException("已存在同名模板：「" + name + "」");
        }
    }

    private SortSpec normalizeSort(SortSpec sort) {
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
