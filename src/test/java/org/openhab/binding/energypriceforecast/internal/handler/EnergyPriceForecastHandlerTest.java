/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal.handler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.openhab.binding.energypriceforecast.internal.EnergyPriceForecastBindingConstants.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.binding.energypriceforecast.internal.TestData;
import org.openhab.binding.energypriceforecast.internal.action.EnergyPriceForecastActions;
import org.openhab.binding.energypriceforecast.internal.api.ApiClient;
import org.openhab.binding.energypriceforecast.internal.api.ApiException;
import org.openhab.binding.energypriceforecast.internal.api.ForecastParser;
import org.openhab.binding.energypriceforecast.internal.model.Forecast;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.library.types.DateTimeType;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.test.storage.VolatileStorage;
import org.openhab.core.thing.Channel;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.binding.ThingHandlerCallback;
import org.openhab.core.thing.binding.builder.ChannelBuilder;
import org.openhab.core.types.State;
import org.openhab.core.types.TimeSeries;
import org.openhab.core.types.UnDefType;

/**
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class EnergyPriceForecastHandlerTest {
    private static final int WAIT = 5000;
    private static final ThingUID UID = new ThingUID(THING_TYPE_FORECAST, "home");

    private final Thing thing = mock(Thing.class);
    private final ThingHandlerCallback callback = mock(ThingHandlerCallback.class);
    private final ApiClient api = mock(ApiClient.class);
    private final PlanStore store = new PlanStore(new VolatileStorage<>());
    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final Map<String, TimeSeries> series = new ConcurrentHashMap<>();
    private final Map<String, Object> settings = new HashMap<>(Map.of("market", "DE"));
    private Instant now = TestData.NOW;
    private @NonNullByDefault({}) EnergyPriceForecastHandler handler;

    @BeforeEach
    void setUp() throws Exception {
        List<Channel> channels = Stream
                .of(PRICE_CURRENT, PRICE_LOW, PRICE_HIGH, PRICE_SPOT, PRICE_FORECAST, CO2_CURRENT, COMBINED_SCORE)
                .map(id -> ChannelBuilder.create(new ChannelUID(UID, id)).build()).toList();
        when(thing.getUID()).thenReturn(UID);
        when(thing.getThingTypeUID()).thenReturn(THING_TYPE_FORECAST);
        when(thing.getStatus()).thenReturn(ThingStatus.ONLINE);
        when(thing.getProperties()).thenReturn(Map.of());
        when(thing.getChannels()).thenReturn(channels);
        when(thing.getConfiguration()).thenAnswer(i -> new Configuration(settings));
        doAnswer(i -> states.put(((ChannelUID) i.getArgument(0)).getId(), i.getArgument(1))).when(callback)
                .stateUpdated(any(), any());
        doAnswer(i -> series.put(((ChannelUID) i.getArgument(0)).getId(), i.getArgument(1))).when(callback)
                .sendTimeSeries(any(), any());
        when(api.fetch(any(), anyBoolean())).thenAnswer(i -> new ForecastParser().parse(TestData.summary()));
        handler = create();
    }

    private EnergyPriceForecastHandler create() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(i -> now);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        EnergyPriceForecastHandler created = new EnergyPriceForecastHandler(thing, api, store, clock);
        created.setCallback(callback);
        return created;
    }

    @AfterEach
    void tearDown() {
        handler.dispose();
    }

    private void start(ThingStatus status, ThingStatusDetail detail) {
        handler.initialize();
        verify(callback, timeout(WAIT).atLeastOnce()).statusUpdated(eq(thing), argThat(status(status, detail)));
        if (status == ThingStatus.ONLINE) {
            // the last state of an update
            verify(callback, timeout(WAIT).atLeastOnce()).stateUpdated(eq(new ChannelUID(UID, QUALITY_CHEAPER_DAY)),
                    any());
        }
    }

    private static org.mockito.ArgumentMatcher<ThingStatusInfo> status(ThingStatus status, ThingStatusDetail detail) {
        return info -> info.getStatus() == status && info.getStatusDetail() == detail;
    }

    private void assertNumber(double expected, String channel) {
        State state = Objects.requireNonNull(states.get(channel), channel);
        assertEquals(expected, ((Number) state).doubleValue(), 1e-6, channel);
    }

    @Test
    void sendsValuesAndSeries() {
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertNumber(0.188, PRICE_CURRENT);
        assertNumber(0.188, PRICE_SPOT);
        // A published price is certain, so its range is the price itself.
        assertNumber(0.188, PRICE_LOW);
        assertNumber(0.188, PRICE_HIGH);
        assertEquals(OnOffType.OFF, states.get(PRICE_FORECAST));
        assertEquals(OnOffType.OFF, states.get(PRICE_PUBLISHED_MISSING));
        assertEquals(OnOffType.OFF, states.get(PRICE_SPIKE_POSSIBLE));
        assertEquals("517.8 g/kWh", String.valueOf(states.get(CO2_CURRENT)));
        assertEquals(new DateTimeType(Instant.parse("2026-12-23T23:00:00Z")), states.get(PRICE_PUBLISHED_UNTIL));
        assertEquals(new DateTimeType(Instant.parse("2026-12-24T21:00:00Z")), states.get(PRICE_FORECAST_UNTIL));
        assertEquals("1.1 %", String.valueOf(states.get(COMBINED_SCORE)));
        assertEquals("94.4 %", String.valueOf(states.get(QUALITY_CHEAPER_DAY)));
        assertNumber(0.01977, QUALITY_TOMORROW_ERROR);
        assertEquals(new DateTimeType(Instant.parse("2026-12-24T00:00:00Z")), states.get("cheapest-window#start"));
        assertEquals(OnOffType.OFF, states.get("cheapest-window#active"));
        assertEquals("0 min", String.valueOf(states.get("cheapest-window#remaining")));

        assertEquals(126, Objects.requireNonNull(series.get(PRICE_CURRENT)).size());
        assertEquals(126, Objects.requireNonNull(series.get(PRICE_LOW)).size());
        assertEquals(48, Objects.requireNonNull(series.get(CO2_CURRENT)).size());
        assertEquals(TimeSeries.Policy.REPLACE, Objects.requireNonNull(series.get(PRICE_CURRENT)).getPolicy());
        assertFalse(series.containsKey(COMBINED_SCORE));
    }

    @Test
    void currentValuesFollowTheClockWithoutARequest() throws Exception {
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        now = Instant.parse("2026-12-24T01:30:00Z");
        handler.handleCommand(new ChannelUID(UID, PRICE_CURRENT), org.openhab.core.types.RefreshType.REFRESH);
        assertEquals(OnOffType.ON, states.get("cheapest-window#active"));
        assertEquals("150 min", String.valueOf(states.get("cheapest-window#remaining")));
        assertEquals(OnOffType.ON, states.get(PRICE_FORECAST));
        assertEquals(OnOffType.ON, states.get(PRICE_PUBLISHED_MISSING));
        assertTrue(((Number) Objects.requireNonNull(states.get(PRICE_HIGH)))
                .doubleValue() > ((Number) Objects.requireNonNull(states.get(PRICE_LOW))).doubleValue());
        now = Instant.parse("2026-12-25T01:30:00Z");
        handler.handleCommand(new ChannelUID(UID, PRICE_CURRENT), org.openhab.core.types.RefreshType.REFRESH);
        assertEquals(UnDefType.UNDEF, states.get(PRICE_CURRENT));
        verify(api, times(1)).fetch(any(), anyBoolean());
    }

    @Test
    void sendsTheSeriesAgainWhileOpenhabStarts() {
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        ChannelUID price = new ChannelUID(UID, PRICE_CURRENT);
        verify(callback, times(1)).sendTimeSeries(eq(price), any());
        for (int minute = 0; minute < 30; minute++) {
            handler.tick();
        }
        verify(callback, times(4)).sendTimeSeries(eq(price), any());
    }

    @Test
    void ownTariffLeavesTheExchangePriceAlone() {
        settings.putAll(Map.of("prices", "own", "surcharge", 0.1659, "vat", 19));
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertNumber(0.421141, PRICE_CURRENT);
        assertNumber(0.188, PRICE_SPOT);
        assertNumber(0.231098, "cheapest-window#average");
        assertNumber(0.031856, QUALITY_MEAN_ERROR);
    }

    @Test
    void theGridChargeOfTheHourCanMoveTheWindow() throws Exception {
        // The cheapest window on the exchange starts at 01:00 local time. A charge on the night makes it another.
        settings.putAll(Map.of("prices", "own", "gridPeak", 0.5, "gridPeakTimes", "22-6"));
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertNumber(0.688, PRICE_CURRENT);
        assertNumber(0.188, PRICE_SPOT);
        java.time.Instant begin = ((DateTimeType) Objects.requireNonNull(states.get("cheapest-window#start")))
                .getInstant();
        int hour = begin.atZone(java.time.ZoneId.of("Europe/Berlin")).getHour();
        assertTrue(hour >= 6 && hour <= 18, () -> begin.toString());
        handler.dispose();
        settings.put("gridPeakTimes", "22 Uhr");
        handler = create();
        start(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR);
    }

    @Test
    void newAmountsApplyFromTheirDay() throws Exception {
        settings.putAll(Map.of("prices", "own", "surcharge", 0.1, "changeFrom", "2026-12-23", "changeSurcharge", 1));
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertNumber(0.288, PRICE_CURRENT);
        now = Instant.parse("2026-12-22T23:00:00Z");
        handler.tick();
        assertNumber(((Number) Objects.requireNonNull(states.get(PRICE_SPOT))).doubleValue() + 1, PRICE_CURRENT);
        handler.dispose();
        settings.put("changeFrom", "1.1.2027");
        handler = create();
        start(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR);
    }

    @Test
    void chargeOrWaitIsUndefinedWithoutFiguresAndSurvivesARestart() throws Exception {
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertEquals(UnDefType.UNDEF, states.get(WAIT_ADVICE));
        assertEquals(UnDefType.UNDEF, states.get(WAIT_ACTIVE));
        handler.dispose();

        doAnswer(i -> new ForecastParser().parse(TestData.summaryWithTable())).when(api).fetch(any(), anyBoolean());
        states.clear();
        clearInvocations(callback);
        handler = create();
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertEquals("WAIT", String.valueOf(states.get(WAIT_ADVICE)));
        assertEquals(new DateTimeType(Instant.parse("2026-12-24T00:00:00Z")), states.get(WAIT_START));
        assertEquals("81 %", String.valueOf(states.get(WAIT_CERTAINTY)));
        assertNumber(0.0259, WAIT_SAVING);
        assertEquals(OnOffType.OFF, states.get(WAIT_ACTIVE));
        assertEquals(UnDefType.UNDEF, states.get(WAIT_REASON));
        State deadline = states.get(WAIT_DEADLINE);
        assertEquals(new DateTimeType(Instant.parse("2026-12-27T21:14:00Z")), deadline);
        handler.dispose();

        // An hour later in a new session: the patience still counts from the first time.
        now = now.plusSeconds(3600);
        states.clear();
        clearInvocations(callback);
        handler = create();
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertEquals(deadline, states.get(WAIT_DEADLINE));
    }

    @Test
    void theEstimateIsASecondRequest() throws Exception {
        settings.putAll(Map.of("prices", "estimate", "postalCode", "10115"));
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        verify(api).fetch(any(), eq(false));
        verify(api).fetch(any(), eq(true));
    }

    @Test
    void theEstimateForGermanyNeedsAPostalCode() throws Exception {
        settings.put("prices", "estimate");
        start(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR);
        verify(api, never()).fetch(any(), anyBoolean());
    }

    @Test
    void theDailyPlanSurvivesARestart() throws Exception {
        settings.put("cheapestHours", 2);
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        State planned = Objects.requireNonNull(states.get("cheapest-hours#average"));
        assertTrue(planned instanceof QuantityType || planned instanceof DecimalType);
        assertEquals(UnDefType.UNDEF, states.get("expensive-hours#active"));
        handler.dispose();

        // After the restart other hours would be cheaper, but the plan of the day stays.
        Forecast forecast = new ForecastParser().parse(TestData.summary());
        doReturn(forecast.with(new org.openhab.binding.energypriceforecast.internal.model.Tariff(1, 0, null, null)))
                .when(api).fetch(any(), anyBoolean());
        states.clear();
        clearInvocations(callback);
        handler = create();
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        assertEquals(planned, states.get("cheapest-hours#average"));
    }

    @Test
    void aFailureBeforeTheFirstAnswerShowsAtTheThing() throws Exception {
        doThrow(new ApiException(ApiException.Kind.TEMPORARY, "@text/error.unreachable")).when(api).fetch(any(),
                anyBoolean());
        start(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR);
    }

    @Test
    void aRefusedMarketIsAMatterOfTheSettings() throws Exception {
        doThrow(new ApiException(ApiException.Kind.CONFIGURATION, "Unknown market.")).when(api).fetch(any(),
                anyBoolean());
        start(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR);
    }

    @Test
    void aRefusedKeyIsSaidButTheFreeHoursStay() throws Exception {
        doReturn(new ForecastParser()
                .parse(TestData.summary().replaceFirst("(\"api_key_state\":\\s*)\"missing\"", "$1\"revoked\"")))
                        .when(api).fetch(any(), anyBoolean());
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        verify(callback, atLeastOnce()).statusUpdated(eq(thing), argThat(
                info -> "@text/status.key-refused [\"revoked\"]".equals(info.getDescription())));
        assertNumber(0.188, PRICE_CURRENT);
    }

    @Test
    void anAnswerAfterDisposeIsDropped() throws Exception {
        doAnswer(i -> {
            handler.dispose();
            return new ForecastParser().parse(TestData.summary());
        }).when(api).fetch(any(), anyBoolean());
        handler.initialize();
        verify(api, timeout(WAIT)).fetch(any(), anyBoolean());
        verify(callback, after(500).never()).stateUpdated(any(), any());
    }

    @Test
    void aRuleFindsTheCheapestPeriod() {
        EnergyPriceForecastActions actions = new EnergyPriceForecastActions();
        actions.setThingHandler(handler);
        Instant end = Instant.parse("2026-12-24T07:00:00Z");
        assertTrue(actions.cheapestPeriod(now, end, java.time.Duration.ofHours(4)).isEmpty());
        start(ThingStatus.ONLINE, ThingStatusDetail.NONE);
        Map<String, Object> best = actions.cheapestPeriod(now, end, java.time.Duration.ofHours(4));
        // The same window as the server found.
        assertEquals(Instant.parse("2026-12-24T00:00:00Z"), best.get("start"));
        assertEquals(0.0283, ((Number) Objects.requireNonNull(best.get("average"))).doubleValue(), 1e-4);
        assertEquals(126, actions.getPrices().size());
        assertTrue(actions.cheapestPeriod(null, end, java.time.Duration.ofHours(4)).isEmpty());
        assertFalse(actions.greenestPeriod(now, end, java.time.Duration.ofHours(4)).isEmpty());
        assertEquals(best, EnergyPriceForecastActions.cheapestPeriod(actions, now, end, java.time.Duration.ofHours(4)));
        assertEquals(126, EnergyPriceForecastActions.getPrices(actions).size());
    }
}
