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
import java.time.LocalDate;
import java.time.ZoneId;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The user's own tariff: (exchange price + surcharge + grid charge of that time) x (1 + VAT).
 *
 * @param surcharge everything the bill adds per kWh at any time of the day, without VAT
 * @param vatPercent VAT rate in percent
 * @param change what applies from a later day on, null if nothing is known to change
 * @param gridCharge null if the grid charge is the same all day and part of the surcharge
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record Tariff(double surcharge, double vatPercent, @Nullable Change change, @Nullable GridCharge gridCharge) {

    /** Taxes and charges change on known days. A forecast that reaches past such a day needs both. */
    public record Change(LocalDate from, double surcharge, double vatPercent) {
    }

    /** The price of the time from start to end, which lies within one day. */
    public double price(double spotPrice, Instant start, Instant end, ZoneId zone) {
        Change later = changeAt(start, zone);
        GridCharge grid = gridCharge;
        double perKwh = (later == null ? surcharge : later.surcharge())
                + (grid == null ? 0 : grid.average(start, end, zone));
        return (spotPrice + perKwh) * factorAt(start, zone);
    }

    /** What one unit of the exchange price adds to the price. */
    public double factorAt(Instant time, ZoneId zone) {
        Change later = changeAt(time, zone);
        return 1 + (later == null ? vatPercent : later.vatPercent()) / 100;
    }

    private @Nullable Change changeAt(Instant time, ZoneId zone) {
        Change later = change;
        return later == null || time.atZone(zone).toLocalDate().isBefore(later.from()) ? null : later;
    }
}
