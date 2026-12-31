/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal;

import java.time.DateTimeException;
import java.time.LocalDate;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.binding.energypriceforecast.internal.model.GridCharge;
import org.openhab.binding.energypriceforecast.internal.model.GridCharge.Rates;
import org.openhab.binding.energypriceforecast.internal.model.GridCharge.Times;
import org.openhab.binding.energypriceforecast.internal.model.Tariff;

/**
 * The settings of a forecast Thing, see thing-types.xml.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class EnergyPriceForecastConfiguration {
    public static final String PRICES_SPOT = "spot";
    public static final String PRICES_OWN = "own";
    public static final String PRICES_ESTIMATE = "estimate";

    public String market = "";
    public String apiKey = "";
    public int refreshInterval = 30;
    public String billingInterval = "quarter";
    public String prices = PRICES_SPOT;
    public double vat = 0;
    public double surcharge = 0;
    public String postalCode = "";
    public String changeFrom = "";
    public double changeSurcharge = 0;
    public double changeVat = 0;
    public double gridStandard = 0;
    public double gridLow = 0;
    public double gridPeak = 0;
    public String gridLowTimes = "";
    public String gridPeakTimes = "";
    public boolean gridLowOnWeekends = false;
    public int gridWinterFrom = 0;
    public int gridWinterTo = 0;
    public double gridWinterStandard = 0;
    public double gridWinterLow = 0;
    public double gridWinterPeak = 0;
    public int windowHours = 4;
    public int cheapestHours = 6;
    public int expensiveHours = 0;
    public int greenestHours = 0;
    public int planBlockHours = 24;
    public int planStartHour = 0;
    public int maxWaitDays = 5;

    public boolean isHourly() {
        return "hour".equals(billingInterval);
    }

    /**
     * The user's own tariff. Only call it if {@link #problem()} has found none.
     */
    public Tariff tariff() {
        String from = changeFrom.trim();
        Rates rates = new Rates(gridLow, gridStandard, gridPeak);
        Rates winter = gridWinterFrom == 0 || gridWinterTo == 0 ? null
                : new Rates(gridWinterLow, gridWinterStandard, gridWinterPeak);
        boolean free = rates.isZero() && (winter == null || winter.isZero());
        return new Tariff(surcharge, vat,
                from.isEmpty() ? null : new Tariff.Change(LocalDate.parse(from), changeSurcharge, changeVat),
                free ? null
                        : new GridCharge(Times.parse(gridLowTimes), Times.parse(gridPeakTimes), gridLowOnWeekends,
                                rates, winter, gridWinterFrom, gridWinterTo));
    }

    /**
     * @return the text key of the first setting that cannot work, an empty string if all can
     */
    public String problem() {
        if (market.isBlank()) {
            return "@text/error.market-missing";
        }
        if (PRICES_ESTIMATE.equals(prices) && "DE".equals(market) && postalCode.isBlank()) {
            return "@text/error.postal-code-missing";
        }
        if (refreshInterval < 15 || windowHours < 1 || windowHours > 24 || planBlockHours < 1 || planBlockHours > 48
                || planStartHour < 0 || planStartHour > 23 || cheapestHours < 0 || expensiveHours < 0
                || greenestHours < 0 || maxWaitDays < 2 || maxWaitDays > 9 || gridWinterFrom < 0 || gridWinterFrom > 12
                || gridWinterTo < 0 || gridWinterTo > 12) {
            return "@text/error.out-of-range";
        }
        if (PRICES_OWN.equals(prices)) {
            try {
                tariff();
            } catch (DateTimeException e) {
                return "@text/error.change-from";
            } catch (IllegalArgumentException e) {
                return "@text/error.grid-times";
            }
        }
        return "";
    }
}
