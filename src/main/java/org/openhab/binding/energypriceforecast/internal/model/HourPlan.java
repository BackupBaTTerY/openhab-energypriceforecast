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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The N best clock hours inside a fixed, repeating block, such as "the 6 cheapest hours of every day" for a heat pump.
 * Unlike the best window they need not be next to each other.
 *
 * The rules are those of our Home Assistant integration and ioBroker adapter:
 * <ul>
 * <li>A plan is picked once per block and then kept. Otherwise every new forecast could move the hours in the middle of
 * the block, and a device that has run three of its six hours would be sent elsewhere for the rest.
 * <li>Only the exchange's auction may move it: once published prices cover the rest of a block that was planned on a
 * forecast, the hours that have not started are picked once more. After that nothing moves.
 * <li>There is no partial plan. If an hour still ahead has no price, there is no plan.
 * </ul>
 *
 * @param key the settings the plan was made with; a plan with another key is out of date
 * @param settled true once the plan rests on published prices
 * @param blockAverage average of all hours the plan could choose from
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record HourPlan(String key, Instant blockStart, Instant blockEnd, boolean settled, double blockAverage,
        List<Window> hours) {

    // 2024-01-01 was a Monday. Counting wall-clock hours from here starts a block at the same local time all year.
    private static final LocalDateTime REFERENCE = LocalDateTime.of(2024, 1, 1, 0, 0);

    /**
     * What to plan.
     *
     * @param highest true to pick the hours with the highest values, false for the lowest
     */
    public record Request(int count, boolean highest, int blockHours, int startHour, ZoneId zone, String basis) {
        String key() {
            return String.join("|", basis, String.valueOf(count), String.valueOf(highest), String.valueOf(blockHours),
                    String.valueOf(startHour), zone.getId());
        }
    }

    private record Picked(List<Window> hours, double average) {
    }

    /**
     * The block that contains the given time.
     */
    static Window block(Instant now, int blockHours, int startHour, ZoneId zone) {
        LocalDateTime reference = REFERENCE.plusHours(startHour);
        long hours = ChronoUnit.SECONDS.between(reference, LocalDateTime.ofInstant(now, zone));
        LocalDateTime start = reference.plusHours(Math.floorDiv(hours, blockHours * 3600L) * blockHours);
        return new Window(start.atZone(zone).toInstant(), start.plusHours(blockHours).atZone(zone).toInstant(), 0);
    }

    /**
     * The plan for the block that contains now: the stored one, the stored one settled by the auction, or a new one.
     *
     * @param slots sorted by start
     * @return null if no hours are asked for or a value inside the block is missing
     */
    public static @Nullable HourPlan update(@Nullable HourPlan stored, List<Slot> slots, Request request, Instant now) {
        if (request.count() < 1) {
            return null;
        }
        Window block = block(now, request.blockHours(), request.startHour(), request.zone());
        List<Slot> published = slots.stream().filter(Slot::published).toList();
        // Only what is still ahead can be settled, the series starts at the present.
        boolean settled = PeriodFinder.average(published, later(block.start(), now), block.end()).isPresent();

        if (stored != null && stored.key.equals(request.key()) && stored.blockStart.equals(block.start())
                && stored.blockEnd.equals(block.end())) {
            if (stored.settled || !settled) {
                return stored;
            }
            HourPlan again = stored.settle(slots, request, now);
            return again == null ? stored : again;
        }
        Picked picked = pick(slots, request.count(), request.highest(), block.start(), block.end(), now);
        return picked == null ? null
                : new HourPlan(request.key(), block.start(), block.end(), settled, picked.average(), picked.hours());
    }

    private @Nullable HourPlan settle(List<Slot> slots, Request request, Instant now) {
        List<Window> all = new ArrayList<>(hours.stream().filter(hour -> !hour.start().isAfter(now)).toList());
        int open = request.count() - all.size();
        if (open < 1) {
            return new HourPlan(key, blockStart, blockEnd, true, blockAverage, hours);
        }
        // Hours that have started stay: a running device must not lose its hour.
        Instant from = now;
        for (Window hour : all) {
            from = later(from, hour.end());
        }
        Picked picked = pick(slots, open, request.highest(), blockStart, blockEnd, from);
        if (picked == null) {
            return null;
        }
        all.addAll(picked.hours());
        return new HourPlan(key, blockStart, blockEnd, true, picked.average(), List.copyOf(all));
    }

    /**
     * The hour the block is already running through is on offer too, cut to what is left of it.
     */
    private static @Nullable Picked pick(List<Slot> slots, int count, boolean highest, Instant blockStart,
            Instant blockEnd, Instant from) {
        List<Window> offered = new ArrayList<>();
        Instant hour = later(blockStart, from.truncatedTo(ChronoUnit.HOURS));
        while (hour.isBefore(blockEnd)) {
            Instant next = hour.plus(1, ChronoUnit.HOURS);
            Instant start = later(hour, from);
            Instant end = next.isBefore(blockEnd) ? next : blockEnd;
            OptionalDouble value = PeriodFinder.average(slots, start, end);
            if (value.isEmpty()) {
                return null;
            }
            offered.add(new Window(start, end, value.getAsDouble()));
            hour = next;
        }
        if (offered.isEmpty()) {
            return null;
        }
        Comparator<Window> best = Comparator.comparingDouble(window -> highest ? -window.average() : window.average());
        List<Window> hours = offered.stream().sorted(best.thenComparing(Window::start)).limit(count)
                .sorted(Comparator.comparing(Window::start)).toList();
        return new Picked(hours, mean(offered));
    }

    private static double mean(List<Window> windows) {
        double total = 0;
        double weight = 0;
        for (Window window : windows) {
            long length = Duration.between(window.start(), window.end()).toMillis();
            total += window.average() * length;
            weight += length;
        }
        return total / weight;
    }

    private static Instant later(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    public boolean isActive(Instant now) {
        return hours.stream().anyMatch(hour -> hour.contains(now));
    }

    public @Nullable Instant nextStart(Instant now) {
        return hours.stream().map(Window::start).filter(start -> start.isAfter(now)).findFirst().orElse(null);
    }

    public double average() {
        return mean(hours);
    }

    /**
     * How far the planned hours lie below the block's average, in percent. Negative for the most expensive hours.
     *
     * @return null if the block's average is zero or below, a share of it would say nothing
     */
    public @Nullable Double saving() {
        return blockAverage > 0 ? (1 - average() / blockAverage) * 100 : null;
    }
}
