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

import static org.openhab.binding.energypriceforecast.internal.EnergyPriceForecastBindingConstants.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import javax.measure.Unit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.EnergyPriceForecastConfiguration;
import org.openhab.binding.energypriceforecast.internal.action.EnergyPriceForecastActions;
import org.openhab.binding.energypriceforecast.internal.api.ApiClient;
import org.openhab.binding.energypriceforecast.internal.api.ApiException;
import org.openhab.binding.energypriceforecast.internal.model.ChargeAdvice;
import org.openhab.binding.energypriceforecast.internal.model.DayWindow;
import org.openhab.binding.energypriceforecast.internal.model.Forecast;
import org.openhab.binding.energypriceforecast.internal.model.HourPlan;
import org.openhab.binding.energypriceforecast.internal.model.Slot;
import org.openhab.binding.energypriceforecast.internal.model.Tariff;
import org.openhab.binding.energypriceforecast.internal.model.WaitTable;
import org.openhab.binding.energypriceforecast.internal.model.Window;
import org.openhab.core.library.types.DateTimeType;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.library.unit.CurrencyUnits;
import org.openhab.core.library.unit.Units;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.binding.BaseThingHandler;
import org.openhab.core.thing.binding.ThingHandlerService;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.openhab.core.types.State;
import org.openhab.core.types.TimeSeries;
import org.openhab.core.types.UnDefType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Asks the API every {@code refreshInterval} minutes and sends the series. What depends on the clock - the current
 * price, whether a window is running - is worked out from the last answer at every full minute, without a request.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class EnergyPriceForecastHandler extends BaseThingHandler {
    private static final Duration FIRST_RETRY = Duration.ofMinutes(2);
    private static final Duration LONG_WAIT = Duration.ofHours(1);
    // While openHAB starts, the first series can come before the service that stores it is ready. Without sending it
    // again a chart would stay empty until the next request.
    private static final Set<Integer> RESEND_AFTER_MINUTES = Set.of(1, 3, 10);
    // With a refused key the API still answers, but only with what is free.
    private static final Set<String> REFUSED_KEY = Set.of("invalid", "invalid_format", "revoked", "inactive",
            "expired");

    private static final String ADVICE = "charge-or-wait";

    private final Logger logger = LoggerFactory.getLogger(EnergyPriceForecastHandler.class);
    private final ApiClient apiClient;
    private final PlanStore planStore;
    private final Clock clock;
    private final Random random = new Random();
    private final Object lock = new Object();

    // Counted up by initialize and dispose, so an answer to an earlier session is dropped.
    private long session;
    private volatile EnergyPriceForecastConfiguration config = new EnergyPriceForecastConfiguration();
    // The user's own tariff, null if another price is shown.
    private volatile @Nullable Tariff tariff;
    // Names the prices everything is picked by. What was picked for other prices is out of date.
    private volatile String priceBasis = "";
    private @Nullable ScheduledFuture<?> pollJob;
    private @Nullable ScheduledFuture<?> clockJob;
    // Exchange prices, and the prices the user wants to see. The same object if that is the exchange price.
    private volatile @Nullable Forecast spot;
    private volatile @Nullable Forecast shown;
    private int failures;
    private int minutesWithData;
    private final Map<String, HourPlan> plans = new HashMap<>();
    private @Nullable DayWindow dayWindow;
    private ChargeAdvice.State adviceState = ChargeAdvice.State.NEW;
    private final Map<String, State> sent = new HashMap<>();

    public EnergyPriceForecastHandler(Thing thing, ApiClient apiClient, PlanStore planStore, Clock clock) {
        super(thing);
        this.apiClient = apiClient;
        this.planStore = planStore;
        this.clock = clock;
    }

    @Override
    public Collection<Class<? extends ThingHandlerService>> getServices() {
        return List.of(EnergyPriceForecastActions.class);
    }

    @Override
    public void initialize() {
        EnergyPriceForecastConfiguration newConfig = getConfigAs(EnergyPriceForecastConfiguration.class);
        String problem = newConfig.problem();
        if (!problem.isEmpty()) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR, problem);
            return;
        }
        updateStatus(ThingStatus.UNKNOWN);
        synchronized (lock) {
            session++;
            config = newConfig;
            Tariff own = EnergyPriceForecastConfiguration.PRICES_OWN.equals(newConfig.prices) ? newConfig.tariff()
                    : null;
            tariff = own;
            priceBasis = String.join("/", newConfig.market, newConfig.prices, newConfig.billingInterval,
                    String.valueOf(own));
            dayWindow = planStore.loadWindow(planName(GROUP_CHEAPEST_WINDOW));
            adviceState = planStore.loadAdvice(planName(ADVICE), adviceBasis());
            spot = null;
            shown = null;
            failures = 0;
            minutesWithData = 0;
            plans.clear();
            for (String group : List.of(GROUP_CHEAPEST_HOURS, GROUP_EXPENSIVE_HOURS, GROUP_GREENEST_HOURS)) {
                HourPlan plan = planStore.load(planName(group));
                if (plan != null) {
                    plans.put(group, plan);
                }
            }
            sent.clear();
            long current = session;
            pollJob = scheduler.schedule(() -> poll(current), 0, TimeUnit.SECONDS);
            Instant now = clock.instant();
            Instant nextMinute = now.truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.MINUTES);
            clockJob = scheduler.scheduleAtFixedRate(this::tick,
                    Duration.between(now, nextMinute).toMillis(), 60_000, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void dispose() {
        synchronized (lock) {
            session++;
            for (ScheduledFuture<?> job : new @Nullable ScheduledFuture<?>[] { pollJob, clockJob }) {
                if (job != null) {
                    job.cancel(true);
                }
            }
            pollJob = null;
            clockJob = null;
            spot = null;
            shown = null;
        }
    }

    @Override
    public void handleRemoval() {
        for (String group : List.of(GROUP_CHEAPEST_HOURS, GROUP_EXPENSIVE_HOURS, GROUP_GREENEST_HOURS)) {
            planStore.save(planName(group), null);
        }
        planStore.saveWindow(planName(GROUP_CHEAPEST_WINDOW), null);
        planStore.saveAdvice(planName(ADVICE), null, ChargeAdvice.State.NEW);
        super.handleRemoval();
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        if (command instanceof RefreshType) {
            synchronized (lock) {
                sent.remove(channelUID.getId());
                sendSeries(channelUID.getId());
                updateClockStates();
            }
        }
    }

    /** Runs without the lock while it waits for the server, so dispose() does not have to. */
    private void poll(long pollSession) {
        EnergyPriceForecastConfiguration settings = config;
        Tariff own = tariff;
        Duration next = Duration.ofMinutes(settings.refreshInterval);
        try {
            Forecast newSpot = apiClient.fetch(settings, false);
            Forecast newShown = own != null ? newSpot.with(own)
                    : EnergyPriceForecastConfiguration.PRICES_ESTIMATE.equals(settings.prices)
                            ? apiClient.fetch(settings, true)
                            : newSpot;
            synchronized (lock) {
                if (session != pollSession) {
                    return;
                }
                accept(newSpot, newShown);
            }
        } catch (ApiException e) {
            synchronized (lock) {
                if (session != pollSession) {
                    return;
                }
                next = fail(e, next);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (RuntimeException e) {
            // Without this the job would end for good and the values would silently grow old.
            logger.warn("Unexpected error while updating {}", thing.getUID(), e);
            next = FIRST_RETRY.multipliedBy(5);
        }
        // Up to a minute more, so that not all installations ask in the same second.
        long delay = next.toMillis() + random.nextInt(60_000);
        synchronized (lock) {
            if (session == pollSession) {
                pollJob = scheduler.schedule(() -> poll(pollSession), delay, TimeUnit.MILLISECONDS);
            }
        }
    }

    private void accept(Forecast newSpot, Forecast newShown) {
        Forecast old = spot;
        spot = newSpot;
        shown = newShown;
        failures = 0;

        Forecast.Source source = newSpot.source();
        String notice = source.notice();
        if (REFUSED_KEY.contains(source.apiKeyState())) {
            updateStatus(ThingStatus.ONLINE, ThingStatusDetail.NONE,
                    "@text/status.key-refused [\"" + source.apiKeyState() + "\"]");
        } else if (notice != null) {
            updateStatus(ThingStatus.ONLINE, ThingStatusDetail.NONE, notice);
        } else {
            updateStatus(ThingStatus.ONLINE);
        }

        Map<String, String> properties = editProperties();
        String attribution = source.attribution();
        Instant issued = source.issued();
        properties.put(PROPERTY_ATTRIBUTION, attribution == null ? "-" : attribution);
        properties.put(PROPERTY_ISSUED, issued == null ? "-" : issued.toString());
        properties.put(PROPERTY_HOURS, String.valueOf(source.allowedHours()));
        properties.put(PROPERTY_PLAN, source.plan());
        updateProperties(properties);

        sendAllSeries();
        updateClockStates();

        Instant until = source.publishedUntil();
        Instant before = old == null ? null : old.source().publishedUntil();
        if (until != null && before != null && until.isAfter(before)) {
            triggerChannel(PRICE_EVENT, EVENT_DAY_AHEAD_AVAILABLE);
        }
    }

    /**
     * One missed request is no reason to report anything while the last answer still covers the present.
     *
     * @return how long to wait
     */
    private Duration fail(ApiException e, Duration interval) {
        failures++;
        String message = e.getMessage();
        logger.debug("Update of {} failed: {}", thing.getUID(), message);
        Forecast last = spot;
        boolean covered = last != null && Slot.at(last.prices(), clock.instant()).isPresent();
        if (e.getKind() == ApiException.Kind.CONFIGURATION) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR, message);
        } else if (failures > 1 || !covered) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR, message);
        }
        if (e.getKind() != ApiException.Kind.TEMPORARY) {
            return interval.compareTo(LONG_WAIT) > 0 ? interval : LONG_WAIT;
        }
        // 2, 4, 8 ... minutes, but no longer than the usual interval
        Duration retry = FIRST_RETRY.multipliedBy(1L << Math.min(failures - 1, 6));
        return retry.compareTo(interval) < 0 ? retry : interval;
    }

    // ---- series ----

    private void sendAllSeries() {
        thing.getChannels().forEach(channel -> sendSeries(channel.getUID().getId()));
    }

    private void sendSeries(String channelId) {
        Forecast exchange = spot;
        Forecast display = shown;
        if (exchange == null || display == null) {
            return;
        }
        switch (channelId) {
            case PRICE_CURRENT -> send(channelId, display.prices(), slot -> price(display, slot.value()));
            case PRICE_LOW -> send(channelId, display.prices(), slot -> low(display, slot));
            case PRICE_HIGH -> send(channelId, display.prices(), slot -> high(display, slot));
            case PRICE_SPOT -> send(channelId, exchange.prices(), slot -> price(exchange, slot.value()));
            case PRICE_FORECAST -> send(channelId, display.prices(), slot -> OnOffType.from(!slot.published()));
            case CO2_CURRENT -> send(channelId, exchange.co2(), slot -> co2(slot.value()));
            default -> {
                // no series
            }
        }
    }

    private void send(String channelId, List<Slot> slots, Function<Slot, State> state) {
        TimeSeries series = new TimeSeries(TimeSeries.Policy.REPLACE);
        for (Slot slot : slots) {
            State value = state.apply(slot);
            if (value != UnDefType.UNDEF) {
                series.add(slot.start(), value);
            }
        }
        if (series.size() > 0) {
            sendTimeSeries(channelId, series);
        }
    }

    /**
     * A published price is certain: both ends of the range are the price itself. That also overwrites the range the
     * same hour had while it was a forecast.
     */
    private static State low(Forecast forecast, Slot slot) {
        return price(forecast, slot.published() ? Double.valueOf(slot.value()) : slot.low());
    }

    private static State high(Forecast forecast, Slot slot) {
        return price(forecast, slot.published() ? Double.valueOf(slot.value()) : slot.high());
    }

    // ---- what depends on the clock ----

    void tick() {
        try {
            synchronized (lock) {
                if (spot != null && RESEND_AFTER_MINUTES.contains(++minutesWithData)) {
                    sendAllSeries();
                }
                updateClockStates();
            }
        } catch (RuntimeException e) {
            // An exception would end the job for good.
            logger.warn("Unexpected error while updating {}", thing.getUID(), e);
        }
    }

    private void updateClockStates() {
        synchronized (lock) {
            Forecast exchange = spot;
            Forecast display = shown;
            if (exchange == null || display == null) {
                return;
            }
            Instant now = clock.instant();
            Slot slot = Slot.at(display.prices(), now).orElse(null);
            Slot spotSlot = Slot.at(exchange.prices(), now).orElse(null);
            Slot co2Slot = Slot.at(exchange.co2(), now).orElse(null);

            set(PRICE_CURRENT, slot == null ? UnDefType.UNDEF : price(display, slot.value()));
            set(PRICE_LOW, slot == null ? UnDefType.UNDEF : low(display, slot));
            set(PRICE_HIGH, slot == null ? UnDefType.UNDEF : high(display, slot));
            set(PRICE_SPOT, spotSlot == null ? UnDefType.UNDEF : price(exchange, spotSlot.value()));
            State forecast = slot == null ? UnDefType.UNDEF : OnOffType.from(!slot.published());
            set(PRICE_FORECAST, forecast);
            // The price for now was settled yesterday. If it is a forecast, the published one is missing.
            set(PRICE_PUBLISHED_MISSING, forecast);
            // "No spike in sight" must not be claimed where nobody looked.
            set(PRICE_SPIKE_POSSIBLE,
                    exchange.source().spikeHint()
                            ? OnOffType.from(exchange.prices().stream()
                                    .anyMatch(price -> price.spikePossible() && price.end().isAfter(now)))
                            : UnDefType.UNDEF);
            set(PRICE_PUBLISHED_UNTIL, time(exchange.source().publishedUntil()));
            set(PRICE_FORECAST_UNTIL, time(display.prices().get(display.prices().size() - 1).end()));
            set(CO2_CURRENT, co2Slot == null ? UnDefType.UNDEF : co2(co2Slot.value()));
            set(COMBINED_SCORE, percent(exchange.score()));

            Function<@Nullable Double, State> asPrice = value -> price(display, value);
            Function<@Nullable Double, State> asCo2 = EnergyPriceForecastHandler::co2;
            setWindow(GROUP_CHEAPEST_WINDOW, cheapestWindow(display, now), now, asPrice);
            setWindow(GROUP_GREENEST_WINDOW, exchange.greenest(), now, asCo2);
            setPlan(GROUP_CHEAPEST_HOURS, display.prices(), config.cheapestHours, false, display, now, asPrice);
            setPlan(GROUP_EXPENSIVE_HOURS, display.prices(), config.expensiveHours, true, display, now, asPrice);
            setPlan(GROUP_GREENEST_HOURS, exchange.co2(), config.greenestHours, false, display, now, asCo2);

            setAdvice(exchange, display, now);

            Forecast.Quality quality = exchange.quality();
            Double share = quality.cheaperDayShare();
            set(QUALITY_MEAN_ERROR, price(exchange, quality.meanError()));
            set(QUALITY_TOMORROW_ERROR, price(exchange, quality.tomorrowError()));
            set(QUALITY_CHEAPER_DAY, percent(share == null ? null : share * 100));
        }
    }

    private void setWindow(String group, @Nullable Window window, Instant now, Function<@Nullable Double, State> value) {
        boolean active = window != null && window.contains(now);
        set(group + "#start", time(window == null ? null : window.start()));
        set(group + "#end", time(window == null ? null : window.end()));
        set(group + "#average", value.apply(window == null ? null : window.average()));
        set(group + "#active", OnOffType.from(active));
        long remaining = window == null || !active ? 0 : (Duration.between(now, window.end()).toSeconds() + 59) / 60;
        set(group + "#remaining", new QuantityType<>(remaining, Units.MINUTE));
    }

    private @Nullable Window cheapestWindow(Forecast display, Instant now) {
        Tariff own = tariff;
        if (own == null || own.gridCharge() == null) {
            return display.cheapest();
        }
        DayWindow old = dayWindow;
        DayWindow found = DayWindow.update(old, priceBasis + "/" + config.windowHours, display.prices(),
                Duration.ofHours(config.windowHours), display.zone(), now);
        if (found != null && !found.equals(old)) {
            dayWindow = found;
            planStore.saveWindow(planName(GROUP_CHEAPEST_WINDOW), found);
        }
        return found == null ? null : found.window();
    }

    private void setAdvice(Forecast exchange, Forecast display, Instant now) {
        WaitTable table = exchange.waitTable();
        Double factor = factor(display, now);
        ChargeAdvice advice = null;
        if (table != null && factor != null && factor > 0 && table.unit().equals(exchange.currency() + "/kWh")) {
            ChargeAdvice.Result result = ChargeAdvice.advise(display.prices(), table,
                    new ChargeAdvice.Request(Duration.ofHours(config.windowHours), Duration.ofDays(config.maxWaitDays),
                            factor),
                    adviceState, now.truncatedTo(ChronoUnit.MINUTES));
            advice = result.advice();
            if (!result.state().equals(adviceState)) {
                adviceState = result.state();
                planStore.saveAdvice(planName(ADVICE), adviceBasis(), adviceState);
            }
        }
        if (advice == null) {
            List.of(WAIT_ADVICE, WAIT_ACTIVE, WAIT_START, WAIT_END, WAIT_AVERAGE, WAIT_CERTAINTY, WAIT_SAVING,
                    WAIT_DEADLINE, WAIT_REASON).forEach(channel -> set(channel, UnDefType.UNDEF));
            return;
        }
        ChargeAdvice.Reason reason = advice.reason();
        Double hitRate = advice.hitRate();
        set(WAIT_ADVICE, new StringType(advice.isWait() ? ADVICE_WAIT : ADVICE_CHARGE));
        set(WAIT_ACTIVE, OnOffType.from(!advice.isWait() && advice.window().contains(now)));
        set(WAIT_START, time(advice.window().start()));
        set(WAIT_END, time(advice.window().end()));
        set(WAIT_AVERAGE, price(display, advice.window().average()));
        set(WAIT_CERTAINTY, percent(hitRate == null ? null : hitRate * 100));
        set(WAIT_SAVING, price(display, advice.saving()));
        set(WAIT_DEADLINE, time(advice.deadline()));
        set(WAIT_REASON, reason == null ? UnDefType.UNDEF : new StringType(reason.name()));
    }

    /**
     * @return what one unit of the exchange price adds to the prices shown, null if the estimate does not say
     */
    private @Nullable Double factor(Forecast display, Instant now) {
        Tariff own = tariff;
        if (own != null) {
            return own.factorAt(now, display.zone());
        }
        if (!EnergyPriceForecastConfiguration.PRICES_ESTIMATE.equals(config.prices)) {
            return 1.0;
        }
        Double vat = display.source().vatPercent();
        return vat == null ? null : 1 + vat / 100;
    }

    private String adviceBasis() {
        return priceBasis + "/" + config.windowHours + "/" + config.maxWaitDays;
    }

    private void setPlan(String group, List<Slot> slots, int count, boolean highest, Forecast forecast, Instant now,
            Function<@Nullable Double, State> value) {
        HourPlan old = plans.get(group);
        HourPlan plan = HourPlan.update(old, slots, new HourPlan.Request(count, highest, config.planBlockHours,
                config.planStartHour, forecast.zone(), priceBasis), now);
        if (plan != old) {
            if (plan == null) {
                plans.remove(group);
            } else {
                plans.put(group, plan);
            }
            planStore.save(planName(group), plan);
        }
        set(group + "#active", count < 1 ? UnDefType.UNDEF : OnOffType.from(plan != null && plan.isActive(now)));
        set(group + "#next-start", time(plan == null ? null : plan.nextStart(now)));
        set(group + "#average", value.apply(plan == null ? null : plan.average()));
        set(group + "#saving", percent(plan == null ? null : plan.saving()));
    }

    private String planName(String group) {
        return thing.getUID() + ":" + group;
    }

    /** Sends a state only when it changed, this runs every minute. */
    private void set(String channelId, State state) {
        if (!state.equals(sent.put(channelId, state))) {
            updateState(channelId, state);
        }
    }

    // ---- states ----

    private static State price(Forecast forecast, @Nullable Double value) {
        if (value == null) {
            return UnDefType.UNDEF;
        }
        BigDecimal rounded = BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
        // Currencies other than openHAB's own are only known with a currency add-on. Then the bare number has to do.
        Unit<?> known = CurrencyUnits.getInstance().getUnit(forecast.currency());
        return known == null ? new DecimalType(rounded)
                : new QuantityType<>(rounded.toPlainString() + " " + forecast.currency() + "/kWh");
    }

    private static State co2(@Nullable Double value) {
        return value == null ? UnDefType.UNDEF : new QuantityType<>(value, Units.GRAM_PER_KILOWATT_HOUR);
    }

    private static State percent(@Nullable Double value) {
        return value == null ? UnDefType.UNDEF : new QuantityType<>(Math.round(value * 10) / 10.0, Units.PERCENT);
    }

    private static State time(@Nullable Instant value) {
        return value == null ? UnDefType.UNDEF : new DateTimeType(value);
    }

    // ---- for the actions ----

    /**
     * @return the prices the user chose to see, empty before the first answer
     */
    public List<Slot> getPrices() {
        Forecast forecast = shown;
        return forecast == null ? List.of() : forecast.prices();
    }

    public List<Slot> getCo2() {
        Forecast forecast = spot;
        return forecast == null ? List.of() : forecast.co2();
    }
}
