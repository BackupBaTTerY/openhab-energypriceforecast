/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal.api;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.model.Forecast;
import org.openhab.binding.energypriceforecast.internal.model.Forecast.Quality;
import org.openhab.binding.energypriceforecast.internal.model.Forecast.Source;
import org.openhab.binding.energypriceforecast.internal.model.Slot;
import org.openhab.binding.energypriceforecast.internal.model.WaitTable;
import org.openhab.binding.energypriceforecast.internal.model.Window;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

/**
 * Turns the API's JSON into a {@link Forecast}. Prices have to be there, everything else may be missing.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class ForecastParser {
    private static final String FORECAST = "forecast";

    private final Gson gson = new Gson();

    public Forecast parse(String json) throws ApiException {
        SummaryResponse response;
        try {
            response = gson.fromJson(json, SummaryResponse.class);
        } catch (JsonParseException e) {
            throw unreadable();
        }
        if (response == null) {
            throw unreadable();
        }
        SummaryResponse.Series series = response.series;
        SummaryResponse.Block price = response.price;
        String currency = price == null ? null : price.currency;
        List<Slot> prices = series == null ? List.of() : slots(series.price);
        if (series == null || currency == null || prices.isEmpty()) {
            throw unreadable();
        }
        return new Forecast(zone(response.timezone), currency, prices, slots(series.co2), window(price),
                window(response.co2), score(response.combined), quality(response), waitTable(response.waitOrCharge),
                source(response));
    }

    private static ApiException unreadable() {
        return new ApiException(ApiException.Kind.TEMPORARY, "@text/error.unreadable");
    }

    private static List<Slot> slots(@Nullable List<SummaryResponse.@Nullable Entry> entries) {
        List<Slot> slots = new ArrayList<>();
        if (entries != null) {
            for (SummaryResponse.Entry entry : entries) {
                if (entry == null) {
                    continue;
                }
                Instant start = instant(entry.start);
                Instant end = instant(entry.end);
                Double value = entry.value;
                if (start == null || end == null || !end.isAfter(start) || value == null || !Double.isFinite(value)) {
                    continue;
                }
                // An entry that does not say what it is counts as a forecast, never as a published price.
                String source = entry.source;
                boolean published = source != null && !FORECAST.equals(source);
                slots.add(new Slot(start, end, value, entry.low, entry.high, published, entry.spikePossible));
            }
        }
        slots.sort(Comparator.comparing(Slot::start));
        return List.copyOf(slots);
    }

    private static @Nullable Window window(SummaryResponse.@Nullable Block block) {
        SummaryResponse.BestWindow window = block == null ? null : block.bestWindow;
        if (window == null) {
            return null;
        }
        Instant start = instant(window.start);
        Instant end = instant(window.end);
        Double average = window.average;
        return start == null || end == null || average == null ? null : new Window(start, end, average);
    }

    private static @Nullable Double score(SummaryResponse.@Nullable Combined combined) {
        SummaryResponse.Score score = combined == null ? null : combined.scoreNow;
        return score == null ? null : score.score;
    }

    private static Quality quality(SummaryResponse response) {
        SummaryResponse.Accuracy accuracy = response.hourlyAccuracy;
        SummaryResponse.CheaperDay cheaperDay = response.cheaperDay;
        SummaryResponse.AccuracyByDay byDay = response.accuracyByDay;
        Double tomorrow = null;
        List<SummaryResponse.@Nullable Day> days = byDay == null ? null : byDay.days;
        if (days != null) {
            for (SummaryResponse.Day day : days) {
                if (day != null && day.day == 1) {
                    tomorrow = day.meanError;
                }
            }
        }
        return new Quality(accuracy == null ? null : accuracy.meanError, tomorrow,
                cheaperDay == null ? null : cheaperDay.share);
    }

    /**
     * @return null if the API sent no table or one with a hole. Half a table would give wrong advice.
     */
    private static @Nullable WaitTable waitTable(SummaryResponse.@Nullable WaitOrCharge table) {
        String unit = table == null ? null : table.unit;
        Double minimum = table == null ? null : table.minimumHitRate;
        List<SummaryResponse.@Nullable View> views = table == null ? null : table.views;
        if (table == null || !table.available || unit == null || minimum == null || views == null) {
            return null;
        }
        List<WaitTable.View> found = new ArrayList<>();
        for (SummaryResponse.View view : views) {
            Double fromHours = view == null ? null : view.fromHours;
            List<SummaryResponse.@Nullable Step> steps = view == null ? null : view.steps;
            if (fromHours == null || steps == null) {
                return null;
            }
            List<WaitTable.Step> foundSteps = new ArrayList<>();
            for (SummaryResponse.Step step : steps) {
                Double from = step == null ? null : step.from;
                Double hitRate = step == null ? null : step.hitRate;
                Double meanSaving = step == null ? null : step.meanSaving;
                if (from == null || hitRate == null || meanSaving == null) {
                    return null;
                }
                foundSteps.add(new WaitTable.Step(from, hitRate, meanSaving));
            }
            found.add(new WaitTable.View(fromHours, List.copyOf(foundSteps)));
        }
        WaitTable result = new WaitTable(unit, minimum, List.copyOf(found));
        return result.isComplete() ? result : null;
    }

    private static Source source(SummaryResponse response) {
        SummaryResponse.Sources sources = response.source;
        SummaryResponse.PriceSource price = sources == null ? null : sources.price;
        SummaryResponse.DayAhead dayAhead = price == null ? null : price.dayAhead;
        SummaryResponse.SpikeHint hint = price == null ? null : price.spikeHint;
        SummaryResponse.Meta meta = response.meta;
        SummaryResponse.Assumptions assumptions = response.assumptions;
        String plan = meta == null ? null : meta.plan;
        String keyState = meta == null ? null : meta.apiKeyState;
        return new Source(instant(price == null ? null : price.issuedAt),
                instant(price == null ? null : price.publishedUntil), dayAhead == null ? null : dayAhead.attribution,
                price != null && price.stale ? price.notice : null,
                assumptions == null ? null : assumptions.vatPercent, hint != null && "ok".equals(hint.status),
                meta == null ? 0 : meta.allowedHours, plan == null ? "" : plan, keyState == null ? "" : keyState);
    }

    private static ZoneId zone(@Nullable String name) throws ApiException {
        try {
            if (name != null) {
                return ZoneId.of(name);
            }
        } catch (DateTimeException e) {
            // handled below
        }
        throw unreadable();
    }

    private static @Nullable Instant instant(@Nullable String text) {
        try {
            return text == null ? null : Instant.parse(text);
        } catch (DateTimeException e) {
            return null;
        }
    }
}
