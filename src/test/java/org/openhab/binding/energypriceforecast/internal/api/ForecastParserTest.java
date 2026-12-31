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

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.binding.energypriceforecast.internal.EnergyPriceForecastConfiguration;
import org.openhab.binding.energypriceforecast.internal.TestData;
import org.openhab.binding.energypriceforecast.internal.model.Forecast;
import org.openhab.binding.energypriceforecast.internal.model.Tariff;
import org.openhab.binding.energypriceforecast.internal.model.WaitTable;
import org.openhab.binding.energypriceforecast.internal.model.Slot;

/**
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class ForecastParserTest {
    private final ForecastParser parser = new ForecastParser();

    @Test
    void readsARealAnswer() throws ApiException {
        Forecast forecast = parser.parse(TestData.summary());
        assertEquals("EUR", forecast.currency());
        assertEquals("Europe/Berlin", forecast.zone().getId());
        assertEquals(126, forecast.prices().size());
        assertEquals(48, forecast.co2().size());

        Slot first = forecast.prices().get(0);
        assertEquals(0.188, first.value());
        assertTrue(first.published());
        assertNull(first.low());
        Slot last = forecast.prices().get(125);
        assertFalse(last.published());
        assertEquals(0.104942, last.low());
        assertEquals(0.181145, last.high());

        assertEquals(Instant.parse("2026-12-24T00:00:00Z"), Objects.requireNonNull(forecast.cheapest()).start());
        assertEquals(157.6, Objects.requireNonNull(forecast.greenest()).average());
        assertEquals(1.1, forecast.score());
        assertEquals(0.031856, forecast.quality().meanError());
        assertEquals(0.01977, forecast.quality().tomorrowError());
        assertEquals(0.9444, forecast.quality().cheaperDayShare());
        assertEquals("Bundesnetzagentur | SMARD.de (CC BY 4.0)", forecast.source().attribution());
        assertEquals(Instant.parse("2026-12-23T23:00:00Z"), forecast.source().publishedUntil());
        assertNull(forecast.source().notice());
        assertTrue(forecast.source().spikeHint());
        assertEquals(48, forecast.source().allowedHours());
        assertEquals("missing", forecast.source().apiKeyState());
    }

    @Test
    void theFormulaChangesPricesButNotTheQuality() throws ApiException {
        Forecast spot = parser.parse(TestData.summary());
        Forecast own = spot.with(new Tariff(0.1659, 19, null, null));
        assertEquals((0.188 + 0.1659) * 1.19, own.prices().get(0).value(), 1e-9);
        assertNull(own.prices().get(0).low());
        assertEquals((0.104942 + 0.1659) * 1.19, Objects.requireNonNull(own.prices().get(125).low()), 1e-9);
        assertEquals((0.0283 + 0.1659) * 1.19, Objects.requireNonNull(own.cheapest()).average(), 1e-9);
        assertEquals(spot.quality(), own.quality());
        assertEquals(spot.co2(), own.co2());
    }

    @Test
    void halfATableForChargeOrWaitIsNoTable() throws ApiException {
        assertNull(parser.parse(TestData.summary()).waitTable());
        WaitTable table = Objects.requireNonNull(parser.parse(TestData.summaryWithTable()).waitTable());
        assertEquals("EUR/kWh", table.unit());
        assertEquals(0.75, table.minimumHitRate());
        assertEquals(new WaitTable.Step(0.005, 0.81, 0.0259), table.lookUp(48, 0.05));
        for (String field : new String[] { "minimum_hit_rate", "from_hours", "hit_rate", "unit\": \"EUR/kWh\", \"mini" }) {
            assertNull(parser.parse(TestData.summaryWithTable().replace("\"" + field, "\"x_" + field)).waitTable(),
                    field);
        }
        assertNull(parser.parse(TestData.summaryWithTable().replace("\"available\": true, \"unit", "\"available\": false, \"unit"))
                .waitTable());
    }

    @Test
    void whatIsMissingStaysEmpty() throws ApiException {
        Forecast forecast = parser.parse("""
                {"timezone":"Europe/Dublin","price":{"currency":"EUR"},"series":{"price":[null,
                {"start":"2027-01-01T00:00:00Z","end":"2027-01-01T01:00:00Z","value":0.1},
                {"start":"2027-01-01T01:00:00Z","end":"2027-01-01T02:00:00Z","value":null},
                {"start":"nonsense","end":"2027-01-01T02:00:00Z","value":0.2}]}}""");
        assertEquals(1, forecast.prices().size());
        // An hour that does not say what it is must not pass as a published price.
        assertFalse(forecast.prices().get(0).published());
        assertTrue(forecast.co2().isEmpty());
        assertNull(forecast.cheapest());
        assertNull(forecast.score());
        assertNull(forecast.quality().meanError());
        assertFalse(forecast.source().spikeHint());
    }

    @Test
    void anOldForecastBringsItsNotice() throws ApiException {
        String old = TestData.summary().replace("\"stale\": false", "\"stale\": true").replace("\"stale\":false",
                "\"stale\":true");
        String text = old.replaceFirst("\"notice\":\\s*null", "\"notice\":\"Forecast is old.\"");
        assertEquals("Forecast is old.", parser.parse(text).source().notice());
    }

    @Test
    void refusesAnAnswerWithoutPrices() {
        for (String text : new String[] { "", "null", "{}", "[]", "<html>", "{\"timezone\":\"Europe/Berlin\"}",
                "{\"price\":{\"currency\":\"EUR\"},\"series\":{\"price\":[]}}" }) {
            assertThrows(ApiException.class, () -> parser.parse(text), text);
        }
    }

    @Test
    void asksForWhatTheSettingsSay() {
        EnergyPriceForecastConfiguration config = new EnergyPriceForecastConfiguration();
        config.market = "DE";
        assertEquals("country=DE&hours=240&window_hours=4&resolution=15m&include_series=true",
                ApiClient.query(config, false));
        config.billingInterval = "hour";
        config.postalCode = " 10 115 ";
        assertEquals("country=DE&hours=240&window_hours=4&resolution=hourly&include_series=true"
                + "&price_mode=retail&plz=10+115", ApiClient.query(config, true));
    }
}
