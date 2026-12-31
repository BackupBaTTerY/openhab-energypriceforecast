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
import java.util.List;
import java.util.OptionalDouble;
import java.util.TreeSet;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * Averages over a series and the best place for an appliance that runs without a break.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class PeriodFinder {
    private PeriodFinder() {
    }

    /**
     * Average over [start, end), every value weighted by how long it holds.
     *
     * @param slots sorted by start
     * @return empty if any part has no value. An average across a gap would quietly misstate that stretch.
     */
    public static OptionalDouble average(List<Slot> slots, Instant start, Instant end) {
        if (!end.isAfter(start)) {
            return OptionalDouble.empty();
        }
        Instant cursor = start;
        double weighted = 0;
        for (Slot slot : slots) {
            if (!slot.end().isAfter(cursor)) {
                continue;
            }
            if (slot.start().isAfter(cursor)) {
                return OptionalDouble.empty();
            }
            Instant until = slot.end().isBefore(end) ? slot.end() : end;
            weighted += slot.value() * Duration.between(cursor, until).toMillis();
            cursor = until;
            if (!cursor.isBefore(end)) {
                return OptionalDouble.of(weighted / Duration.between(start, end).toMillis());
            }
        }
        return OptionalDouble.empty();
    }

    /**
     * The uninterrupted period with the lowest average that starts no earlier and ends no later than asked for.
     * Of equally good ones the first.
     *
     * @return null if the series does not cover any such period
     */
    public static @Nullable Window lowest(List<Slot> slots, Instant earliestStart, Instant latestEnd,
            Duration duration) {
        if (duration.isZero() || duration.isNegative()) {
            return null;
        }
        // The average changes on a straight line between slot borders, so the best period starts or ends at one.
        TreeSet<Instant> starts = new TreeSet<>();
        starts.add(earliestStart);
        for (Slot slot : slots) {
            starts.add(slot.start());
            starts.add(slot.end().minus(duration));
        }
        Window best = null;
        for (Instant start : starts.tailSet(earliestStart)) {
            Instant end = start.plus(duration);
            if (end.isAfter(latestEnd)) {
                break;
            }
            OptionalDouble average = average(slots, start, end);
            if (average.isPresent() && (best == null || average.getAsDouble() < best.average() - 1e-9)) {
                best = new Window(start, end, average.getAsDouble());
            }
        }
        return best;
    }
}
