package com.get.astock.model;

/**
 * One intraday sample.
 *
 * @param time   HH:mm
 * @param price  traded price
 * @param avg    running average price (volume weighted)
 * @param volume volume in lots (手)
 * @param amount turnover in CNY
 */
public record QuotePoint(String time, double price, double avg, double volume, double amount) {
}
