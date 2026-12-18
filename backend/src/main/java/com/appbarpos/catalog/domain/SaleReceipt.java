package com.appbarpos.catalog.domain;

import java.util.List;

public record SaleReceipt(String id, long totalMinor, List<Line> lines, long occurredAt,
                          String paymentMethod, String accountName, String accountId, String performedBy) {
    public SaleReceipt(String id, long totalMinor, List<Line> lines, long occurredAt, String paymentMethod, String accountName, String accountId) {
        this(id, totalMinor, lines, occurredAt, paymentMethod, accountName, accountId, null);
    }
    public record Line(Product product, long quantity, long unitPriceMinor, long subtotalMinor,
                       String lineId, Boolean hasFruit, Product beverage) {
        public Line(Product product, long quantity, long unitPriceMinor, long subtotalMinor) {
            this(product, quantity, unitPriceMinor, subtotalMinor, null, null, null);
        }
    }
}
