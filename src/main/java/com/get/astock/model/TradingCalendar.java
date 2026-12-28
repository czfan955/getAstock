package com.get.astock.model;

import java.util.List;

public record TradingCalendar(
        String today,
        String latest,
        List<String> tradingDays,
        long fetchedAt) {
}
