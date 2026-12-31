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
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class PeriodFinderTest {
    private static final Instant START = Instant.parse("2026-12-09T00:00:00Z");
    private static final Instant END = START.plus(Duration.ofHours(6));

    private static List<Slot> hours(double... values) {
        return IntStream.range(0, values.length).mapToObj(i -> new Slot(START.plus(Duration.ofHours(i)),
                START.plus(Duration.ofHours(i + 1)), values[i], null, null, true, false)).toList();
    }

    @Test
    void findsTheCheapestPeriod() {
        Window best = Objects
                .requireNonNull(PeriodFinder.lowest(hours(5, 4, 1, 2, 9, 9), START, END, Duration.ofHours(2)));
        assertEquals(new Window(START.plus(Duration.ofHours(2)), START.plus(Duration.ofHours(4)), 1.5), best);
    }

    @Test
    void endsAtASlotBorderIfThatIsCheaper() {
        // 90 minutes: the cheap hour 03:00 and the half before it, not the half after it
        Window best = Objects
                .requireNonNull(PeriodFinder.lowest(hours(9, 9, 2, 1, 5, 9), START, END, Duration.ofMinutes(90)));
        assertEquals(START.plus(Duration.ofMinutes(150)), best.start());
        assertEquals((2 * 30 + 60) / 90.0, best.average(), 1e-9);
    }

    @Test
    void keepsToTheTimesAskedFor() {
        Window best = Objects.requireNonNull(PeriodFinder.lowest(hours(1, 9, 4, 3, 1, 1),
                START.plus(Duration.ofMinutes(20)), START.plus(Duration.ofHours(4)), Duration.ofHours(1)));
        assertEquals(START.plus(Duration.ofHours(3)), best.start());
    }

    @Test
    void neverAveragesAcrossAGap() {
        List<Slot> gap = List.of(hours(1, 1, 1).get(0), hours(1, 1, 1).get(2));
        assertNull(PeriodFinder.lowest(gap, START, END, Duration.ofHours(2)));
        assertTrue(PeriodFinder.average(gap, START, START.plus(Duration.ofHours(3))).isEmpty());
    }

    @Test
    void hasNoAnswerBeyondTheSeries() {
        assertNull(PeriodFinder.lowest(hours(1, 2), START, END, Duration.ofHours(3)));
        assertNull(PeriodFinder.lowest(hours(1, 2), START, END, Duration.ZERO));
        assertNull(PeriodFinder.lowest(List.of(), START, END, Duration.ofHours(1)));
    }
}
