package com.get.astock.model;

import java.util.List;

public record MinuteSeries(
        String date,
        String granularity,
        double preClose,
        boolean available,
        String message,
        List<QuotePoint> points) {
}
