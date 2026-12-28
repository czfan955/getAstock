package com.get.astock.web;

import com.get.astock.model.KlineSeries;
import com.get.astock.model.MinuteSeries;
import com.get.astock.model.SearchResponse;
import com.get.astock.model.SortSpec;
import com.get.astock.model.Template;
import com.get.astock.model.TradingCalendar;
import com.get.astock.service.QuoteService;
import com.get.astock.service.StockSearchService;
import com.get.astock.service.TemplateService;
import com.get.astock.service.TradingCalendarService;
import com.get.astock.web.dto.ReorderRequest;
import com.get.astock.web.dto.SearchRequest;
import com.get.astock.web.dto.TemplateRequest;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ApiController {

    private final TemplateService templateService;
    private final StockSearchService searchService;
    private final TradingCalendarService calendarService;
    private final QuoteService quoteService;
    private final RedisConnectionFactory redisConnectionFactory;

    public ApiController(
            TemplateService templateService,
            StockSearchService searchService,
            TradingCalendarService calendarService,
            QuoteService quoteService,
            RedisConnectionFactory redisConnectionFactory) {
        this.templateService = templateService;
        this.searchService = searchService;
        this.calendarService = calendarService;
        this.quoteService = quoteService;
        this.redisConnectionFactory = redisConnectionFactory;
    }

    // ------------------------------------------------------------- templates

    @GetMapping("/templates")
    public List<Template> templates() {
        return templateService.list();
    }

    @PostMapping("/templates")
    public ResponseEntity<Template> createTemplate(@RequestBody TemplateRequest request) {
        Template created = templateService.create(request.name(), request.keyword(), request.sort());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/templates/{id}")
    public Template updateTemplate(@PathVariable String id, @RequestBody TemplateRequest request) {
        return templateService.update(id, request.name(), request.keyword(), request.sort());
    }

    @DeleteMapping("/templates/{id}")
    public ResponseEntity<Void> deleteTemplate(@PathVariable String id) {
        templateService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/templates/{id}/sort")
    public Template saveSort(@PathVariable String id, @RequestBody SortSpec sort) {
        return templateService.saveSort(id, sort);
    }

    @PostMapping("/templates/reorder")
    public List<Template> reorderTemplates(@RequestBody ReorderRequest request) {
        return templateService.reorder(request.ids());
    }

    // ---------------------------------------------------------------- search

    @PostMapping("/search")
    public SearchResponse search(@RequestBody SearchRequest request) {
        return searchService.search(request);
    }

    // ------------------------------------------------------------- quotes

    @GetMapping("/calendar")
    public TradingCalendar calendar() {
        return calendarService.get();
    }

    @GetMapping("/quote/minute")
    public MinuteSeries minute(@RequestParam String secid, @RequestParam(required = false) String date) {
        return quoteService.minute(secid, date);
    }

    @GetMapping("/quote/kline")
    public KlineSeries kline(@RequestParam String secid, @RequestParam(defaultValue = "60") int lmt) {
        return quoteService.kline(secid, lmt);
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        boolean redisUp = false;
        RedisConnection connection = null;
        try {
            connection = redisConnectionFactory.getConnection();
            connection.ping();
            redisUp = true;
        } catch (Exception e) {
            redisUp = false;
        } finally {
            if (connection != null) {
                try {
                    connection.close();
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
        return Map.of("status", "ok", "redis", redisUp ? "up" : "down");
    }
}
