package com.example.waterrefillingstationsystem.models;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

public final class DateWindow {
    private static final TimeZone STATION_ZONE = TimeZone.getTimeZone("Asia/Manila");
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    public final long start;
    public final long end;

    private DateWindow(Calendar first, Calendar afterLast) {
        start = first.getTimeInMillis();
        end = afterLast.getTimeInMillis();
        if (end <= start) throw new IllegalArgumentException("Select a valid date range.");
    }

    public static DateWindow day(long now) {
        Calendar first = midnight(now);
        Calendar next = (Calendar) first.clone();
        next.add(Calendar.DATE, 1);
        return new DateWindow(first, next);
    }

    public static DateWindow week(long now) {
        Calendar first = midnight(now);
        int sinceMonday = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        first.add(Calendar.DATE, -sinceMonday);
        Calendar next = (Calendar) first.clone();
        next.add(Calendar.DATE, 7);
        return new DateWindow(first, next);
    }

    public static DateWindow month(long now) {
        Calendar first = midnight(now);
        first.set(Calendar.DAY_OF_MONTH, 1);
        Calendar next = (Calendar) first.clone();
        next.add(Calendar.MONTH, 1);
        return new DateWindow(first, next);
    }

    public static DateWindow pickerRange(long firstUtc, long lastUtc) {
        Calendar first = fromPicker(firstUtc);
        Calendar next = fromPicker(lastUtc);
        next.add(Calendar.DATE, 1);
        return new DateWindow(first, next);
    }

    public String label() {
        String first = format(start, "MMM d, yyyy");
        String last = format(end - 1, "MMM d, yyyy");
        return first.equals(last) ? first : first + " – " + last;
    }

    public static String dateTime(long time) {
        return format(time, "MMM d, yyyy · h:mm a");
    }

    public boolean contains(long millis) {
        return start <= millis && millis < end;
    }

    private static String format(long time, String pattern) {
        SimpleDateFormat formatter = new SimpleDateFormat(pattern, Locale.ENGLISH);
        formatter.setTimeZone(STATION_ZONE);
        return formatter.format(new Date(time));
    }

    private static Calendar midnight(long time) {
        Calendar calendar = new GregorianCalendar(STATION_ZONE);
        calendar.setTimeInMillis(time);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar;
    }

    private static Calendar fromPicker(long time) {
        Calendar date = new GregorianCalendar(UTC);
        date.setTimeInMillis(time);
        Calendar stationDay = new GregorianCalendar(STATION_ZONE);
        stationDay.clear();
        stationDay.set(date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH));
        return stationDay;
    }
}
