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
import org.openhab.core.thing.ThingTypeUID;

/**
 * Names used in the XML files and in the code.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class EnergyPriceForecastBindingConstants {
    public static final String BINDING_ID = "energypriceforecast";
    public static final ThingTypeUID THING_TYPE_FORECAST = new ThingTypeUID(BINDING_ID, "forecast");

    public static final String PRICE_CURRENT = "price#current";
    public static final String PRICE_LOW = "price#low";
    public static final String PRICE_HIGH = "price#high";
    public static final String PRICE_SPOT = "price#spot";
    public static final String PRICE_FORECAST = "price#forecast";
    public static final String PRICE_SPIKE_POSSIBLE = "price#spike-possible";
    public static final String PRICE_PUBLISHED_MISSING = "price#published-missing";
    public static final String PRICE_PUBLISHED_UNTIL = "price#published-until";
    public static final String PRICE_FORECAST_UNTIL = "price#forecast-until";
    public static final String PRICE_EVENT = "price#event";
    public static final String EVENT_DAY_AHEAD_AVAILABLE = "DAY_AHEAD_AVAILABLE";

    public static final String CO2_CURRENT = "co2#current";
    public static final String COMBINED_SCORE = "combined#score";

    public static final String GROUP_CHEAPEST_WINDOW = "cheapest-window";
    public static final String GROUP_GREENEST_WINDOW = "greenest-window";
    public static final String GROUP_CHEAPEST_HOURS = "cheapest-hours";
    public static final String GROUP_EXPENSIVE_HOURS = "expensive-hours";
    public static final String GROUP_GREENEST_HOURS = "greenest-hours";

    public static final String QUALITY_MEAN_ERROR = "quality#mean-error";
    public static final String QUALITY_TOMORROW_ERROR = "quality#tomorrow-error";
    public static final String QUALITY_CHEAPER_DAY = "quality#cheaper-day";

    public static final String PROPERTY_ATTRIBUTION = "publishedPricesFrom";
    public static final String PROPERTY_ISSUED = "forecastIssued";
    public static final String PROPERTY_HOURS = "priceHoursAhead";
    public static final String PROPERTY_PLAN = "plan";
}
