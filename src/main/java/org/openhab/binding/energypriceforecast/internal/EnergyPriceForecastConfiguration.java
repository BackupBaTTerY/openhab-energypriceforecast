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

import org.eclipse.jdt.annotation.NonNullByDefault;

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
    public int windowHours = 4;
    public int cheapestHours = 6;
    public int expensiveHours = 0;
    public int greenestHours = 0;
    public int planBlockHours = 24;
    public int planStartHour = 0;

    public boolean isHourly() {
        return "hour".equals(billingInterval);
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
                || greenestHours < 0) {
            return "@text/error.out-of-range";
        }
        return "";
    }
}
