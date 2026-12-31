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

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntToDoubleFunction;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.openhab.binding.energypriceforecast.internal.model.ChargeAdvice.Reason;
import org.openhab.binding.energypriceforecast.internal.model.ChargeAdvice.State;
import org.openhab.binding.energypriceforecast.internal.model.WaitTable.Step;
import org.openhab.binding.energypriceforecast.internal.model.WaitTable.View;

/**
 * The cases are those of our Home Assistant integration, with the same numbers.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class ChargeAdviceTest {
    private static final Instant NOW = Instant.parse("2026-12-22T17:00:00Z");
    private static final WaitTable TABLE = new WaitTable("EUR/kWh", 0.7, List.of(
            new View(0, List.of(new Step(0, 0.47, -0.002), new Step(0.02, 0.67, 0.008), new Step(0.04, 0.81, 0.026))),
            new View(72, List.of(new Step(0, 0.52, -0.001), new Step(0.02, 0.76, 0.015), new Step(0.04, 0.87, 0.035))),
            new View(120, List.of(new Step(0, 0.57, 0.001), new Step(0.02, 0.8, 0.019), new Step(0.04, 0.88, 0.04)))));

    private State state = State.NEW;
    private int length = 2;
    private int patience = 5;
    private double factor = 1;
    private int published = 0;

    private static Instant at(double hours) {
        return NOW.plusSeconds(Math.round(hours * 3600));
    }

    /** 0.20 in every hour but the given ones. */
    private static IntToDoubleFunction cheap(double price, int first, int last) {
        return hour -> first <= hour && hour <= last ? price : 0.20;
    }

    private @Nullable ChargeAdvice adviceAt(Instant now, int hours, IntToDoubleFunction prices) {
        List<Slot> slots = new ArrayList<>();
        for (int hour = 0; hour < hours; hour++) {
            slots.add(new Slot(at(hour), at(hour + 1), prices.applyAsDouble(hour), null, null, hour < published,
                    false));
        }
        ChargeAdvice.Result result = ChargeAdvice.advise(slots, TABLE,
                new ChargeAdvice.Request(Duration.ofHours(length), Duration.ofDays(patience), factor), state, now);
        state = result.state();
        return result.advice();
    }

    private ChargeAdvice advise(Instant now, int hours, IntToDoubleFunction prices) {
        return Objects.requireNonNull(adviceAt(now, hours, prices));
    }

    private ChargeAdvice fresh(int hours, IntToDoubleFunction prices) {
        state = State.NEW;
        return advise(NOW, hours, prices);
    }

    @Test
    void aClearlyCheaperLaterWindowIsWorthWaitingFor() {
        ChargeAdvice advice = fresh(120, cheap(0.15, 90, 91));
        assertTrue(advice.isWait());
        assertEquals(at(90), advice.window().start());
        assertEquals(0.88, advice.hitRate());
        assertEquals(0.04, advice.saving());
        assertEquals(NOW.plus(Duration.ofDays(5)), advice.deadline());
        assertEquals(NOW, state.waitingSince());
    }

    @Test
    void otherwiseChargeSoonAndSayWhy() {
        assertEquals(Reason.CHEAPER_NOW, fresh(120, cheap(0.1, 3, 4)).reason());
        assertEquals(Reason.CHEAPER_NOW, fresh(120, hour -> 0.2).reason());
        ChargeAdvice advice = fresh(120, cheap(0.19, 90, 91));
        assertEquals(Reason.NOT_SURE_ENOUGH, advice.reason());
        assertEquals(0.57, advice.hitRate());
        assertNull(advice.saving());
        assertTrue(advice.window().start().isBefore(at(24)));
        assertNull(state.waitingSince());
    }

    @Test
    void theSavingIsLookedUpWithoutAndShownWithVat() {
        // 0.045 at the socket is 0.0375 on the exchange with 20 % VAT: a step lower.
        assertEquals(0.04, fresh(120, cheap(0.155, 90, 91)).saving());
        factor = 1.2;
        ChargeAdvice advice = fresh(120, cheap(0.155, 90, 91));
        assertEquals(0.8, advice.hitRate());
        assertEquals(0.019 * 1.2, Objects.requireNonNull(advice.saving()), 1e-9);
    }

    @Test
    void publishedPricesAreCertainHoweverSmallTheDifference() {
        published = 30;
        ChargeAdvice advice = fresh(30, cheap(0.199, 26, 27));
        assertEquals(1.0, advice.hitRate());
        assertEquals(0.001, Objects.requireNonNull(advice.saving()), 1e-9);
    }

    @Test
    void theViewIsTheShorterOfForecastAndPatience() {
        IntToDoubleFunction prices = cheap(0.175, 40, 41);
        assertEquals(0.67, fresh(48, prices).hitRate());
        assertEquals(0.76, fresh(80, prices).hitRate());
        assertEquals(0.8, fresh(120, prices).hitRate());
        patience = 2;
        assertEquals(0.67, fresh(120, prices).hitRate());
    }

    @Test
    void aWindowThatIsWaitedForNeverVanishesOnItsWayIn() {
        length = 4;
        for (int minutes = 0; minutes < 50 * 60; minutes += 15) {
            ChargeAdvice advice = advise(NOW.plusSeconds(minutes * 60), 120, cheap(0.15, 50, 53));
            assertEquals(at(50), advice.window().start(), () -> state.toString());
        }
        assertNotNull(state.window());
    }

    @Test
    void aWaitGoesOnAtALowerRateThanItTakesToBeginOne() {
        fresh(120, cheap(0.15, 90, 91));
        State waiting = state;
        assertTrue(advise(at(1), 120, cheap(0.19, 90, 91)).isWait());
        state = State.NEW;
        assertFalse(advise(at(1), 120, cheap(0.19, 90, 91)).isWait());
        // Below one in two it ends: 47 % with less than three days in view.
        state = waiting;
        assertEquals(Reason.NOT_SURE_ENOUGH, advise(at(1), 72, cheap(0.19, 70, 71)).reason());
    }

    @Test
    void aCheaperWindowEveryDayDoesNotPutTheChargeOffForever() {
        ChargeAdvice advice = advise(NOW, 120, hour -> 5 - 0.02 * hour);
        for (int hour = 1; hour < 24 * 7 && advice.isWait(); hour++) {
            advice = advise(at(hour), hour + 120, h -> 5 - 0.02 * h);
        }
        Instant deadline = NOW.plus(Duration.ofDays(5));
        assertFalse(advice.isWait());
        assertFalse(advice.window().end().isAfter(deadline));
        assertFalse(advice.window().end().isBefore(deadline.minus(Duration.ofHours(3))));
    }

    @Test
    void atTheEndOfThePatienceTheCheapestWindowLeftIsNamed() {
        state = new State(at(-1), null, null);
        ChargeAdvice advice = advise(at(96), 240,
                hour -> hour == 200 || hour == 201 ? 0 : hour == 100 || hour == 101 ? 0.1 : 0.2);
        assertEquals(Reason.DEADLINE, advice.reason());
        assertEquals(at(100), advice.window().start());
    }

    @Test
    void anAdviceToChargeStaysUntilItsWindowIsOver() {
        assertEquals(at(3), fresh(120, cheap(0.1, 3, 4)).window().start());
        // A later window has become much cheaper, but the car is charging.
        IntToDoubleFunction changed = hour -> hour == 90 || hour == 91 ? 0 : hour == 3 || hour == 4 ? 0.1 : 0.2;
        for (int hour : new int[] { 1, 3, 4 }) {
            ChargeAdvice advice = advise(at(hour), 120, changed);
            assertEquals(Reason.ADVICE_KEPT, advice.reason());
            assertEquals(at(3), advice.window().start());
        }
        assertTrue(advise(at(5), 120, changed).isWait());
    }

    @Test
    void newPricesMoveAWindowThatHasNotBegun() {
        fresh(120, cheap(0.1, 10, 11));
        ChargeAdvice advice = advise(at(1), 120, cheap(0.1, 15, 16));
        assertEquals(Reason.ADVICE_KEPT, advice.reason());
        assertEquals(at(15), advice.window().start());
    }

    @Test
    void tooFewPricesGiveNoAdvice() {
        assertNull(adviceAt(NOW, 0, hour -> 0.2));
        assertNull(adviceAt(NOW, 1, hour -> 0.2));
    }

    @Test
    void theLastStepThatIsReachedCounts() {
        assertEquals(new Step(0.02, 0.67, 0.008), TABLE.lookUp(71.9, 0.0399));
        assertEquals(new Step(0.04, 0.87, 0.035), TABLE.lookUp(72, 0.04));
        assertTrue(TABLE.isComplete());
        assertFalse(new WaitTable("EUR/kWh", 0.7, List.of()).isComplete());
        assertFalse(new WaitTable("EUR/kWh", 0.7, List.of(new View(48, TABLE.views().get(0).steps()))).isComplete());
        assertFalse(new WaitTable("EUR/kWh", 0.7, List.of(new View(0, List.of()))).isComplete());
    }
}
