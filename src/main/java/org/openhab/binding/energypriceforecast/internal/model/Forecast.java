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

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * One answer of the API, checked and in the types the binding works with.
 * Series are sorted by time. Anything the API could not deliver is null or empty.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record Forecast(ZoneId zone, String currency, List<Slot> prices, List<Slot> co2, @Nullable Window cheapest,
        @Nullable Window greenest, @Nullable Double score, Quality quality, Source source) {

    /**
     * How well the forecast did lately, always measured on the exchange price.
     */
    public record Quality(@Nullable Double meanError, @Nullable Double tomorrowError, @Nullable Double cheaperDayShare) {
    }

    /**
     * Where the values come from and what this installation may see.
     *
     * @param notice what the user should know, e.g. that the forecast is old
     * @param spikeHint true if a missing mark means "no spike expected" rather than "not known"
     */
    public record Source(@Nullable Instant issued, @Nullable Instant publishedUntil, @Nullable String attribution,
            @Nullable String notice, boolean spikeHint, int allowedHours, String plan, String apiKeyState) {
    }

    /**
     * @return the same forecast with every price put through the formula; the quality figures stay as they are
     */
    public Forecast with(PriceFormula formula) {
        List<Slot> shown = prices.stream()
                .map(slot -> new Slot(slot.start(), slot.end(), formula.apply(slot.value()), apply(formula, slot.low()),
                        apply(formula, slot.high()), slot.published(), slot.spikePossible()))
                .toList();
        Window window = cheapest;
        Window shownWindow = window == null ? null
                : new Window(window.start(), window.end(), formula.apply(window.average()));
        return new Forecast(zone, currency, shown, co2, shownWindow, greenest, score, quality, source);
    }

    private static @Nullable Double apply(PriceFormula formula, @Nullable Double value) {
        return value == null ? null : formula.apply(value);
    }
}
