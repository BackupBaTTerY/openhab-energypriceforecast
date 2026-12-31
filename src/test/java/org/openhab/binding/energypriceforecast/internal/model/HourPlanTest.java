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

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The same cases as in the tests of our ioBroker adapter, so both give the same plan.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class HourPlanTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant MIDNIGHT = Instant.parse("2026-12-08T23:00:00Z");
    private static final double[] DAY = { 30, 28, 10, 12, 25, 40, 50, 45, 30, 20, 8, 9, 15, 22, 35, 48, 60, 70, 65, 50,
            40, 33, 27, 26 };

    private static Instant hour(double hours) {
        return MIDNIGHT.plusSeconds((long) (hours * 3600));
    }

    /** Hourly prices as quarter hours, like the API's, without those that are over. */
    private static List<Slot> series(double[] values, int publishedHours, Instant from) {
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < values.length * 4; i++) {
            Instant start = MIDNIGHT.plusSeconds(i * 900L);
            Instant end = start.plusSeconds(900);
            if (end.isAfter(from)) {
                slots.add(new Slot(start, end, values[i / 4], null, null, i / 4 < publishedHours, false));
            }
        }
        return slots;
    }

    private static HourPlan.Request request(int count, boolean highest) {
        return new HourPlan.Request(count, highest, 24, 0, BERLIN, "DE");
    }

    private static HourPlan plan(@Nullable HourPlan stored, List<Slot> slots, int count, Instant now) {
        return Objects.requireNonNull(HourPlan.update(stored, slots, request(count, false), now));
    }

    private static List<Long> starts(HourPlan plan) {
        return plan.hours().stream().map(hour -> Duration.between(MIDNIGHT, hour.start()).toHours()).toList();
    }

    private static double[] changed(int from, int to, double value) {
        return IntStream.range(0, 24).mapToDouble(i -> i >= from && i < to ? value : DAY[i]).toArray();
    }

    @Test
    void picksTheCheapestHoursWhereverTheyLie() {
        HourPlan plan = plan(null, series(DAY, 24, MIDNIGHT), 4, MIDNIGHT);
        assertEquals(List.of(2L, 3L, 10L, 11L), starts(plan));
        assertTrue(plan.settled());
        assertEquals(9.75, plan.average(), 1e-9);
        assertEquals((1 - 9.75 / plan.blockAverage()) * 100, Objects.requireNonNull(plan.saving()), 1e-9);
    }

    @Test
    void picksTheMostExpensiveHours() {
        HourPlan plan = Objects
                .requireNonNull(HourPlan.update(null, series(DAY, 24, MIDNIGHT), request(3, true), MIDNIGHT));
        assertEquals(List.of(16L, 17L, 18L), starts(plan));
    }

    @Test
    void makesNoPlanWhileAPriceIsMissing() {
        double[] short20 = IntStream.range(0, 20).mapToDouble(i -> DAY[i]).toArray();
        assertNull(HourPlan.update(null, series(short20, 20, MIDNIGHT), request(4, false), MIDNIGHT));
        assertNull(HourPlan.update(null, series(DAY, 24, MIDNIGHT), request(0, false), MIDNIGHT));
    }

    @Test
    void keepsThePlanWhenTheForecastChanges() {
        HourPlan first = plan(null, series(DAY, 12, MIDNIGHT), 4, MIDNIGHT);
        assertFalse(first.settled());
        assertSame(first, plan(first, series(changed(12, 24, 1), 12, hour(5)), 4, hour(5)));
    }

    @Test
    void picksOnceMoreWhenTheAuctionSettlesTheBlock() {
        HourPlan first = plan(null, series(DAY, 4, MIDNIGHT), 4, MIDNIGHT);
        HourPlan settled = plan(first, series(changed(20, 22, 1), 24, hour(5)), 4, hour(5));
        // 02:00 and 03:00 have run and stay, the other two move.
        assertEquals(List.of(2L, 3L, 20L, 21L), starts(settled));
        assertTrue(settled.settled());
        assertSame(settled, plan(settled, series(DAY, 24, hour(6)), 4, hour(6)));
    }

    @Test
    void neverTakesARunningHourAway() {
        HourPlan first = plan(null, series(DAY, 4, MIDNIGHT), 4, MIDNIGHT);
        HourPlan settled = plan(first, series(changed(20, 24, 1), 24, hour(10.5)), 4, hour(10.5));
        assertEquals(List.of(2L, 3L, 10L, 20L), starts(settled));
    }

    @Test
    void startsOverForANewBlockAndForOtherSettings() {
        HourPlan first = plan(null, series(DAY, 24, MIDNIGHT), 4, MIDNIGHT);
        assertNull(HourPlan.update(first, series(DAY, 24, MIDNIGHT), request(4, false), hour(24)));
        assertEquals(List.of(10L, 11L), starts(plan(first, series(DAY, 24, MIDNIGHT), 2, MIDNIGHT)));
    }

    @Test
    void offersWhatIsLeftOfTheRunningHour() {
        HourPlan plan = plan(null, series(DAY, 24, hour(2.5)), 3, hour(2.5));
        assertEquals(new Window(hour(2.5), hour(3), 10), plan.hours().get(0));
        assertTrue(plan.isActive(hour(2.5)));
        assertEquals(hour(10), plan.nextStart(hour(3.5)));
        assertNull(plan.nextStart(hour(23)));
    }

    @Test
    void aFreeDayHasNoSaving() {
        assertNull(plan(null, series(new double[24], 24, MIDNIGHT), 4, MIDNIGHT).saving());
    }

    @Test
    void blocksFollowTheLocalClockAcrossTheClockChange() {
        // 25 October 2026 has 25 hours in Berlin, 28 March 2027 has 23.
        Window autumn = HourPlan.block(Instant.parse("2026-10-25T12:00:00Z"), 24, 0, BERLIN);
        assertEquals(Instant.parse("2026-10-24T22:00:00Z"), autumn.start());
        assertEquals(Instant.parse("2026-10-25T23:00:00Z"), autumn.end());
        Window spring = HourPlan.block(Instant.parse("2027-03-28T12:00:00Z"), 24, 0, BERLIN);
        assertEquals(Duration.ofHours(23), Duration.between(spring.start(), spring.end()));
        Window evening = HourPlan.block(Instant.parse("2026-12-09T03:00:00Z"), 12, 6, BERLIN);
        assertEquals(Instant.parse("2026-12-08T17:00:00Z"), evening.start());
        assertEquals(Instant.parse("2026-12-09T05:00:00Z"), evening.end());
    }
}
