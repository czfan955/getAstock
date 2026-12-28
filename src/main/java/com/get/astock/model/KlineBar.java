package com.get.astock.model;

public record KlineBar(
        String date,
        double open,
        double close,
        double high,
        double low,
        double volume,
        double amount,
        double pct) {
}
