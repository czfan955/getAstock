package com.get.astock.model;

import java.util.List;

public record KlineSeries(
        String secid,
        String name,
        double preClose,
        List<KlineBar> bars) {
}
