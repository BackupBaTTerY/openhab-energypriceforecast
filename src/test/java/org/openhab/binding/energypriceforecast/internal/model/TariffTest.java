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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.binding.energypriceforecast.internal.model.GridCharge.Rates;
import org.openhab.binding.energypriceforecast.internal.model.GridCharge.Times;

/**
 * Grid charges by time of day, amounts that change on a known day, and the window picked with them.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class TariffTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Rates RATES = new Rates(0.01, 0.08, 0.13);

    private static GridCharge grid(String low, String peak, boolean weekend) {
        return new GridCharge(Times.parse(low), Times.parse(peak), weekend, RATES, null, 0, 0);
    }

    /** Local time in Berlin. */
    private static Instant at(String local) {
        return java.time.LocalDateTime.parse(local).atZone(BERLIN).toInstant();
    }

    @Test
    void readsTimesFromAPriceSheet() {
        assertEquals(List.of(new Times(360, 480), new Times(1035, 1245)), Times.parse("06:00-08:00, 17:15\u201320:45"));
        assertEquals(List.of(new Times(1320, 360)), Times.parse("22-6"));
        assertEquals(List.of(new Times(1080, 0)), Times.parse("18:00-24:00"));
        assertEquals(List.of(), Times.parse(" "));
        for (String wrong : List.of("6 Uhr", "06:10-08:00", "06:00-06:00", "0-24", "25-26", "06:60-07:00")) {
            assertThrows(IllegalArgumentException.class, () -> Times.parse(wrong), wrong);
        }
        assertThrows(IllegalArgumentException.class, () -> grid("22-6", "5-8", false));
    }

    @Test
    void chargesByLocalTimeWeekendAndSeason() {
        GridCharge grid = grid("22:00-06:00", "17:15-20:45", true);
        assertEquals(0.01, grid.rateAt(at("2026-12-23T23:30"), BERLIN));
        assertEquals(0.01, grid.rateAt(at("2026-12-23T05:45"), BERLIN));
        assertEquals(0.08, grid.rateAt(at("2026-12-23T06:00"), BERLIN));
        assertEquals(0.13, grid.rateAt(at("2026-12-23T17:15"), BERLIN));
        assertEquals(0.01, grid.rateAt(at("2026-12-26T18:00"), BERLIN), "Saturday");
        assertEquals(0.13, grid("22-6", "17-21", false).rateAt(at("2026-12-26T18:00"), BERLIN));
        // a quarter standard, three quarters peak
        assertEquals((0.08 + 3 * 0.13) / 4, grid.average(at("2026-12-23T17:00"), at("2026-12-23T18:00"), BERLIN), 1e-9);

        GridCharge seasons = new GridCharge(List.of(), List.of(), false, RATES, new Rates(1, 2, 3), 11, 3);
        assertEquals(2, seasons.rateAt(at("2026-12-23T12:00"), BERLIN));
        assertEquals(2, seasons.rateAt(at("2027-03-31T12:00"), BERLIN));
        assertEquals(0.08, seasons.rateAt(at("2027-04-01T12:00"), BERLIN));
    }

    @Test
    void newAmountsStartAtLocalMidnight() {
        Tariff tariff = new Tariff(0.10, 19, new Tariff.Change(LocalDate.of(2027, 1, 1), 0.05, 7), null);
        Instant before = at("2026-12-31T23:45");
        Instant after = at("2027-01-01T00:00");
        assertEquals(0.20 * 1.19, tariff.price(0.10, before, after, BERLIN), 1e-9);
        assertEquals(0.15 * 1.07, tariff.price(0.10, after, after.plusSeconds(900), BERLIN), 1e-9);
        assertEquals(1.07, tariff.factorAt(after, BERLIN), 1e-9);
    }

    @Test
    void theGridChargeCarriesVat() {
        Tariff tariff = new Tariff(0.02, 20, null, grid("22-6", "", false));
        Instant night = at("2026-12-23T23:00");
        assertEquals((0.10 + 0.02 + 0.01) * 1.2, tariff.price(0.10, night, night.plusSeconds(3600), BERLIN), 1e-9);
    }

    @Test
    void theWindowOfTheDayStaysOnceItRunsAndThenItIsTomorrows() {
        Instant midnight = at("2026-12-23T00:00");
        List<Slot> slots = new ArrayList<>();
        for (int hour = 0; hour < 72; hour++) {
            double price = hour == 13 || hour == 14 ? 0.1 : hour == 38 || hour == 39 ? 0.05 : 0.2;
            Instant start = midnight.plus(Duration.ofHours(hour));
            slots.add(new Slot(start, start.plusSeconds(3600), price, null, null, true, false));
        }
        Duration two = Duration.ofHours(2);
        DayWindow today = Objects.requireNonNull(
                DayWindow.update(null, "a", slots, two, BERLIN, at("2026-12-23T09:07")));
        assertEquals(at("2026-12-23T13:00"), today.window().start());
        // While it runs, the hours it began with are no longer on offer. It stays all the same.
        Instant running = at("2026-12-23T14:30");
        List<Slot> rest = slots.stream().filter(slot -> slot.end().isAfter(running)).toList();
        assertEquals(today, DayWindow.update(today, "a", rest, two, BERLIN, running));
        // Over: tomorrow's, also at the next look.
        DayWindow next = DayWindow.update(today, "a", slots, two, BERLIN, at("2026-12-23T15:00"));
        assertEquals(at("2026-12-24T14:00"), Objects.requireNonNull(next).window().start());
        assertEquals(next, DayWindow.update(next, "a", slots, two, BERLIN, at("2026-12-23T16:00")));
        // Other settings start again, and with too little left of today it is tomorrow's too.
        assertEquals(at("2026-12-23T16:00"), Objects
                .requireNonNull(DayWindow.update(next, "b", slots, two, BERLIN, at("2026-12-23T16:00"))).window().start());
        assertEquals(next, DayWindow.update(null, "a", slots, two, BERLIN, at("2026-12-23T23:00")));
    }
}
