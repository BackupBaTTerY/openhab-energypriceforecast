/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal.model;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * A grid charge that depends on the time of day, as it stands on the grid operator's price sheet: a low, a standard
 * and a peak rate, without VAT. Outside the low and the peak times the standard rate applies.
 *
 * Public holidays are left out on purpose: operators treat them differently, and a wrong calendar would move a plan
 * on exactly the days a household notices.
 *
 * @param winter other rates from the month winterFrom to the month winterTo, null for the same all year
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record GridCharge(List<Times> low, List<Times> peak, boolean lowOnWeekends, Rates rates, @Nullable Rates winter,
        int winterFrom, int winterTo) {
    // Meters count in quarter hours, and so do the price sheets.
    private static final int QUARTER = 15;
    private static final int DAY = 24 * 60;
    private static final Pattern TIMES = Pattern
            .compile("\\s*(\\d{1,2})(?::(\\d{2}))?\\s*[-\u2013\u2014]\\s*(\\d{1,2})(?::(\\d{2}))?\\s*");

    /** The three amounts per kWh. */
    public record Rates(double low, double standard, double peak) {
        public boolean isZero() {
            return low == 0 && standard == 0 && peak == 0;
        }
    }

    /** Minutes after local midnight. The end is not part of it, and may lie on the next day. */
    public record Times(int start, int end) {
        boolean contains(int minute) {
            return start < end ? start <= minute && minute < end : minute >= start || minute < end;
        }

        /**
         * Reads "06:00-08:00, 17:15-20:45". Bare hours such as "22-6" are fine too.
         *
         * @throws IllegalArgumentException if the text is anything else
         */
        public static List<Times> parse(String text) {
            List<Times> all = new ArrayList<>();
            for (String part : text.split("[,;\\n]")) {
                if (part.isBlank()) {
                    continue;
                }
                Matcher matcher = TIMES.matcher(part);
                if (!matcher.matches()) {
                    throw new IllegalArgumentException(part);
                }
                int start = minutes(matcher.group(1), matcher.group(2)) % DAY;
                int end = minutes(matcher.group(3), matcher.group(4)) % DAY;
                if (start == end) {
                    throw new IllegalArgumentException(part);
                }
                all.add(new Times(start, end));
            }
            return List.copyOf(all);
        }

        private static int minutes(String hours, @Nullable String minutes) {
            int rest = minutes == null ? 0 : Integer.parseInt(minutes);
            int total = Integer.parseInt(hours) * 60 + rest;
            if (rest > 59 || total > DAY || total % QUARTER != 0) {
                throw new IllegalArgumentException(hours + ":" + minutes);
            }
            return total;
        }
    }

    public GridCharge {
        for (int minute = 0; minute < DAY; minute += QUARTER) {
            if (contains(low, minute) && contains(peak, minute)) {
                throw new IllegalArgumentException("low and peak times overlap");
            }
        }
    }

    private static boolean contains(List<Times> times, int minute) {
        return times.stream().anyMatch(part -> part.contains(minute));
    }

    double rateAt(Instant time, ZoneId zone) {
        ZonedDateTime local = time.atZone(zone);
        Rates other = winter;
        Rates season = other != null && isWinter(local.getMonthValue()) ? other : rates;
        int minute = local.getHour() * 60 + local.getMinute();
        if (lowOnWeekends && local.getDayOfWeek().compareTo(DayOfWeek.SATURDAY) >= 0 || contains(low, minute)) {
            return season.low();
        }
        return contains(peak, minute) ? season.peak() : season.standard();
    }

    /** Winter usually runs across New Year. */
    private boolean isWinter(int month) {
        return winterFrom <= winterTo ? winterFrom <= month && month <= winterTo
                : month >= winterFrom || month <= winterTo;
    }

    /**
     * The average rate from start to end. A clock hour can be a quarter peak and three quarters standard.
     */
    public double average(Instant start, Instant end, ZoneId zone) {
        double total = 0;
        int count = 0;
        for (Instant time = start; time.isBefore(end); time = time.plus(Duration.ofMinutes(QUARTER))) {
            total += rateAt(time, zone);
            count++;
        }
        return count == 0 ? rateAt(start, zone) : total / count;
    }
}
