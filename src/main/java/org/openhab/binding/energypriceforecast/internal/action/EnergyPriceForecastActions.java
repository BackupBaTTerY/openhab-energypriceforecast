/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal.action;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.handler.EnergyPriceForecastHandler;
import org.openhab.binding.energypriceforecast.internal.model.PeriodFinder;
import org.openhab.binding.energypriceforecast.internal.model.Slot;
import org.openhab.binding.energypriceforecast.internal.model.Window;
import org.openhab.core.automation.Visibility;
import org.openhab.core.automation.annotation.ActionInput;
import org.openhab.core.automation.annotation.ActionOutput;
import org.openhab.core.automation.annotation.ActionOutputs;
import org.openhab.core.automation.annotation.RuleAction;
import org.openhab.core.thing.binding.ThingActions;
import org.openhab.core.thing.binding.ThingActionsScope;
import org.openhab.core.thing.binding.ThingHandler;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ServiceScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a rule can ask: when is the best time to run something that takes this long and must be done by then?
 *
 * @author Hendrik Soppa - Initial contribution
 */
@Component(scope = ServiceScope.PROTOTYPE, service = EnergyPriceForecastActions.class)
@ThingActionsScope(name = "energypriceforecast")
@NonNullByDefault
public class EnergyPriceForecastActions implements ThingActions {
    private final Logger logger = LoggerFactory.getLogger(EnergyPriceForecastActions.class);

    private @Nullable EnergyPriceForecastHandler handler;

    @RuleAction(label = "@text/action.cheapest-period.label", description = "@text/action.cheapest-period.description")
    public @ActionOutputs({
            @ActionOutput(name = "start", label = "@text/action.output.start.label", type = "java.time.Instant"),
            @ActionOutput(name = "end", label = "@text/action.output.end.label", type = "java.time.Instant"),
            @ActionOutput(name = "average", label = "@text/action.output.average.label", type = "java.math.BigDecimal") }) Map<String, Object> cheapestPeriod(
                    @ActionInput(name = "earliestStart", label = "@text/action.input.earliest-start.label", type = "java.time.Instant") @Nullable Instant earliestStart,
                    @ActionInput(name = "latestEnd", label = "@text/action.input.latest-end.label", type = "java.time.Instant") @Nullable Instant latestEnd,
                    @ActionInput(name = "duration", label = "@text/action.input.duration.label", type = "java.time.Duration") @Nullable Duration duration) {
        EnergyPriceForecastHandler handler = this.handler;
        return handler == null ? Map.of() : period(handler.getPrices(), earliestStart, latestEnd, duration);
    }

    @RuleAction(label = "@text/action.greenest-period.label", description = "@text/action.greenest-period.description")
    public @ActionOutputs({
            @ActionOutput(name = "start", label = "@text/action.output.start.label", type = "java.time.Instant"),
            @ActionOutput(name = "end", label = "@text/action.output.end.label", type = "java.time.Instant"),
            @ActionOutput(name = "average", label = "@text/action.output.average.label", type = "java.math.BigDecimal") }) Map<String, Object> greenestPeriod(
                    @ActionInput(name = "earliestStart", label = "@text/action.input.earliest-start.label", type = "java.time.Instant") @Nullable Instant earliestStart,
                    @ActionInput(name = "latestEnd", label = "@text/action.input.latest-end.label", type = "java.time.Instant") @Nullable Instant latestEnd,
                    @ActionInput(name = "duration", label = "@text/action.input.duration.label", type = "java.time.Duration") @Nullable Duration duration) {
        EnergyPriceForecastHandler handler = this.handler;
        return handler == null ? Map.of() : period(handler.getCo2(), earliestStart, latestEnd, duration);
    }

    @RuleAction(label = "@text/action.prices.label", description = "@text/action.prices.description", visibility = Visibility.HIDDEN)
    public @ActionOutput(name = "result", type = "java.util.Map<java.time.Instant, java.math.BigDecimal>") Map<Instant, BigDecimal> getPrices() {
        EnergyPriceForecastHandler handler = this.handler;
        Map<Instant, BigDecimal> prices = new TreeMap<>();
        if (handler != null) {
            handler.getPrices().forEach(slot -> prices.put(slot.start(), decimal(slot.value())));
        }
        return prices;
    }

    // Rules in openHAB's own rule language call these static twins.

    public static Map<String, Object> cheapestPeriod(@Nullable ThingActions actions, @Nullable Instant earliestStart,
            @Nullable Instant latestEnd, @Nullable Duration duration) {
        return own(actions).cheapestPeriod(earliestStart, latestEnd, duration);
    }

    public static Map<String, Object> greenestPeriod(@Nullable ThingActions actions, @Nullable Instant earliestStart,
            @Nullable Instant latestEnd, @Nullable Duration duration) {
        return own(actions).greenestPeriod(earliestStart, latestEnd, duration);
    }

    public static Map<Instant, BigDecimal> getPrices(@Nullable ThingActions actions) {
        return own(actions).getPrices();
    }

    private static EnergyPriceForecastActions own(@Nullable ThingActions actions) {
        if (actions instanceof EnergyPriceForecastActions own) {
            return own;
        }
        throw new IllegalArgumentException("Not the actions of an energypriceforecast Thing");
    }

    private Map<String, Object> period(List<Slot> slots, @Nullable Instant earliestStart, @Nullable Instant latestEnd,
            @Nullable Duration duration) {
        if (earliestStart == null || latestEnd == null || duration == null) {
            logger.warn("Earliest start, latest end and duration are all needed.");
            return Map.of();
        }
        Window window = PeriodFinder.lowest(slots, earliestStart, latestEnd, duration);
        if (window == null) {
            logger.info("No period of {} between {} and {} is covered by the forecast.", duration, earliestStart,
                    latestEnd);
            return Map.of();
        }
        return Map.of("start", window.start(), "end", window.end(), "average", decimal(window.average()));
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
    }

    @Override
    public void setThingHandler(ThingHandler handler) {
        if (handler instanceof EnergyPriceForecastHandler forecastHandler) {
            this.handler = forecastHandler;
        }
    }

    @Override
    public @Nullable ThingHandler getThingHandler() {
        return handler;
    }
}
