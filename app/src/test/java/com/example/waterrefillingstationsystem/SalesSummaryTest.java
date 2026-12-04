package com.example.waterrefillingstationsystem;

import com.example.waterrefillingstationsystem.models.DateWindow;
import com.example.waterrefillingstationsystem.models.Sale;
import com.example.waterrefillingstationsystem.models.SalesSummary;

import org.junit.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SalesSummaryTest {
    @Test public void countsOrderOnceAndGroupsByProductIdDespiteRename() {
        Sale first = new Sale("order1", "Customer", "CASH", 4250, 0, Arrays.asList(
                new Sale.Line("p1", "5 gallon refill", 3, 1000),
                new Sale.Line("p2", "Bottle", 1, 1250)));
        Sale second = new Sale("order2", "Customer", "GCASH", 3000, 0,
                Collections.singletonList(new Sale.Line("p1", "Purified refill", 2, 1500)));
        SalesSummary summary = SalesSummary.calculate(Arrays.asList(first, second, first));

        assertEquals(2, summary.count);
        assertEquals(7250, summary.revenueCents);
        assertEquals(5, summary.products.get(0).units());
        assertEquals(6000, summary.products.get(0).revenueCents());
        assertEquals("Bottle", summary.products.get(1).name);
    }

    @Test public void emptyHistoryHasZeroRevenue() {
        SalesSummary summary = SalesSummary.calculate(Collections.emptyList());
        assertEquals(0, summary.count);
        assertEquals(0, summary.revenueCents);
        assertTrue(summary.products.isEmpty());
    }

    @Test public void manilaDayStartsAtFourPmUtcPreviousDay() {
        DateWindow day = DateWindow.day(time("2026-12-05T00:00:00Z"));
        assertEquals(time("2026-12-04T16:00:00Z"), day.start);
        assertTrue(day.contains(time("2026-12-05T15:59:59Z")));
        assertFalse(day.contains(time("2026-12-05T16:00:00Z")));
    }

    @Test public void weeklyAndMonthlyFiltersUseStationCalendar() {
        long today = time("2026-12-04T21:00:00Z");
        assertEquals(time("2026-11-29T16:00:00Z"), DateWindow.week(today).start);
        assertEquals(time("2026-12-06T16:00:00Z"), DateWindow.week(today).end);
        assertEquals(time("2026-11-30T16:00:00Z"), DateWindow.month(today).start);
        assertEquals(time("2026-12-31T16:00:00Z"), DateWindow.month(today).end);
    }

    @Test public void customFilterIncludesEntireSelectedEndDay() {
        DateWindow range = DateWindow.pickerRange(time("2026-12-03T00:00:00Z"), time("2026-12-05T00:00:00Z"));
        assertEquals(time("2026-12-02T16:00:00Z"), range.start);
        assertEquals(time("2026-12-05T16:00:00Z"), range.end);
        assertTrue(range.contains(time("2026-12-05T15:59:59Z")));
    }

    private static long time(String value) { return Instant.parse(value).toEpochMilli(); }
}
