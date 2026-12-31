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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The cheapest window of a day, picked here instead of on the server. That is only needed with a grid charge that
 * depends on the time of day: the server does not know it, and it can make other hours the cheapest.
 *
 * Like the server's window it is the one of today until it is over, then the one of tomorrow. It may move while it is
 * still ahead. Once it has begun it stays, so a running appliance is not switched off half-way.
 *
 * @param key the settings it was picked with
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record DayWindow(String key, LocalDate day, Window window) {

    public static @Nullable DayWindow update(@Nullable DayWindow stored, String key, List<Slot> slots,
            Duration duration, ZoneId zone, Instant now) {
        LocalDate day = now.atZone(zone).toLocalDate();
        if (stored != null && stored.key.equals(key)) {
            if (stored.window.contains(now)) {
                return stored;
            }
            if (stored.day.isAfter(day)) {
                day = stored.day;
            } else if (stored.day.equals(day) && !now.isBefore(stored.window.end())) {
                day = day.plusDays(1);
            }
        }
        DayWindow found = find(key, day, slots, duration, zone, now);
        // Too little may be left of today.
        return found == null ? find(key, day.plusDays(1), slots, duration, zone, now) : found;
    }

    private static @Nullable DayWindow find(String key, LocalDate day, List<Slot> slots, Duration duration,
            ZoneId zone, Instant now) {
        Instant start = day.atStartOfDay(zone).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        Window window = PeriodFinder.lowest(slots, start.isAfter(now) ? start : now, end, duration);
        return window == null ? null : new DayWindow(key, day, window);
    }
}
