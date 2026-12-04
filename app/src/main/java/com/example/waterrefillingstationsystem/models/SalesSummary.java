package com.example.waterrefillingstationsystem.models;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SalesSummary {
    public final long revenueCents;
    public final int count;
    public final List<ProductTotal> products;

    private SalesSummary(long revenueCents, int count, List<ProductTotal> products) {
        this.revenueCents = revenueCents;
        this.count = count;
        this.products = Collections.unmodifiableList(products);
    }

    public static SalesSummary calculate(List<Sale> sales) {
        Set<String> orderIds = new HashSet<>();
        Map<String, ProductTotal> totals = new HashMap<>();
        long revenue = 0;
        for (Sale sale : sales) {
            if (!orderIds.add(sale.id)) continue;
            revenue += sale.totalCents;
            for (Sale.Line line : sale.items) {
                ProductTotal product = totals.get(line.productId);
                if (product == null) {
                    product = new ProductTotal(line.name);
                    totals.put(line.productId, product);
                }
                product.units += line.quantity;
                product.revenueCents += line.quantity * line.unitPriceCents;
            }
        }
        List<ProductTotal> ranked = new ArrayList<>(totals.values());
        ranked.sort(Comparator.comparingLong((ProductTotal item) -> item.units).reversed()
                .thenComparing(item -> item.name, String.CASE_INSENSITIVE_ORDER));
        return new SalesSummary(revenue, orderIds.size(), ranked);
    }

    public static final class ProductTotal {
        public final String name;
        private long units;
        private long revenueCents;

        private ProductTotal(String name) { this.name = name; }

        public long units() { return units; }
        public long revenueCents() { return revenueCents; }
    }
}
