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
        @Nullable Window greenest, @Nullable Double score, Quality quality, @Nullable WaitTable waitTable,
        Source source) {

    /**
     * How well the forecast did lately, always measured on the exchange price.
     */
    public record Quality(@Nullable Double meanError, @Nullable Double tomorrowError, @Nullable Double cheaperDayShare) {
    }

    /**
     * Where the values come from and what this installation may see.
     *
     * @param notice what the user should know, e.g. that the forecast is old
     * @param vatPercent VAT rate inside the API's estimate of the household price, null for exchange prices
     * @param spikeHint true if a missing mark means "no spike expected" rather than "not known"
     */
    public record Source(@Nullable Instant issued, @Nullable Instant publishedUntil, @Nullable String attribution,
            @Nullable String notice, @Nullable Double vatPercent, boolean spikeHint, int allowedHours, String plan, String apiKeyState) {
    }

    /**
     * @return the same forecast with every price put through the tariff; the quality figures stay as they are
     */
    public Forecast with(Tariff tariff) {
        List<Slot> shown = prices.stream()
                .map(slot -> new Slot(slot.start(), slot.end(), price(tariff, slot, slot.value()),
                        optionalPrice(tariff, slot, slot.low()), optionalPrice(tariff, slot, slot.high()),
                        slot.published(), slot.spikePossible()))
                .toList();
        Window window = cheapest;
        Window shownWindow = window == null ? null
                : new Window(window.start(), window.end(),
                        tariff.price(window.average(), window.start(), window.end(), zone));
        return new Forecast(zone, currency, shown, co2, shownWindow, greenest, score, quality, waitTable,
                source);
    }

    private double price(Tariff tariff, Slot slot, double spotPrice) {
        return tariff.price(spotPrice, slot.start(), slot.end(), zone);
    }

    private @Nullable Double optionalPrice(Tariff tariff, Slot slot, @Nullable Double spotPrice) {
        return spotPrice == null ? null : price(tariff, slot, spotPrice);
    }
}
