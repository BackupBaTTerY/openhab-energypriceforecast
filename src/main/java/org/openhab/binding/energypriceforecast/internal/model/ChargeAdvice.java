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

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * Charge soon or wait: is a later, cheaper window worth waiting for?
 *
 * Two windows of the same length are compared in the price the user pays: the cheapest one that starts in the next 24
 * hours, and the cheapest one after that. How often waiting for such a saving paid off comes from the {@link WaitTable}.
 *
 * The saving the forecast promises is never shown. Picking the lowest of many uncertain prices picks the luckiest guess
 * as well, so on average less arrives. The table's mean saving is shown instead. Where both windows consist of published
 * prices nothing is uncertain, and the difference itself is the saving.
 *
 * The rules are those of our Home Assistant integration. Nothing here knows whether the car has been charged: after the
 * window is over the comparison simply starts again.
 *
 * @param reason why it says to charge soon, null if it says to wait
 * @param hitRate share of similar cases in which waiting was cheaper, null if there was nothing to judge
 * @param saving per kWh, null if it says to charge soon
 * @param deadline when the waiting ends at the latest, null if it says to charge soon
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record ChargeAdvice(Window window, @Nullable Reason reason, @Nullable Double hitRate, @Nullable Double saving,
        @Nullable Instant deadline) {

    public enum Reason {
        /** No later window is cheaper. */
        CHEAPER_NOW,
        /** One is, but too rarely in the end. */
        NOT_SURE_ENOUGH,
        /** No later window fits before the deadline. */
        DEADLINE,
        /** Said earlier, and its window is not over yet. */
        ADVICE_KEPT
    }

    /**
     * What has to survive until the next look, and a restart.
     *
     * @param waitingSince The user's patience counts from here. Without it a new, even cheaper window comes into view
     *            every day, and the charge is put off for good.
     * @param chargeUntil end of the time the advice to charge was given for
     * @param window the window that advice names. A price that moves by a tenth of a cent must not take back what a
     *            charger is already acting on.
     */
    public record State(@Nullable Instant waitingSince, @Nullable Instant chargeUntil, @Nullable Window window) {
        public static final State NEW = new State(null, null, null);
    }

    /** @param advice null if the prices do not cover the next 24 hours */
    public record Result(@Nullable ChargeAdvice advice, State state) {
    }

    /**
     * @param patience how long to wait at most
     * @param factor what one unit of the exchange price adds to the prices in slots: the user's VAT. The table is in
     *            exchange prices.
     */
    public record Request(Duration length, Duration patience, double factor) {
    }

    private static final Duration SOON = Duration.ofHours(24);
    // A wait that has begun goes on down to this rate. The advice is looked at many times a day; ending a wait at the
    // rate it takes to begin one would end it at the first bad moment.
    private static final double KEEP_WAITING_RATE = 0.5;

    public boolean isWait() {
        return reason == null;
    }

    public static Result advise(List<Slot> slots, WaitTable table, Request request, State state, Instant now) {
        Duration length = request.length();
        Window kept = state.window();
        Instant chargeUntil = state.chargeUntil();
        if (kept != null && chargeUntil != null && now.isBefore(kept.end())) {
            if (now.isBefore(kept.start())) {
                // Not started yet: the auction may still move it, within the time it was given for.
                Window moved = PeriodFinder.lowest(slots, now, chargeUntil, length);
                kept = moved == null ? kept : moved;
            }
            return charge(Reason.ADVICE_KEPT, kept, null, chargeUntil);
        }

        Instant waitingSince = state.waitingSince();
        Instant since = waitingSince == null ? now : waitingSince;
        Instant deadline = since.plus(request.patience());
        Instant tomorrow = now.plus(SOON);
        Instant soonEnd = earlier(tomorrow.plus(length), deadline.isAfter(tomorrow) ? deadline : tomorrow);
        Window soon = PeriodFinder.lowest(slots, now, soonEnd, length);
        if (soon == null) {
            return new Result(null, state);
        }
        // The two ranges meet without a gap, or a window that is waited for would vanish from both on its way in.
        Instant until = earlier(deadline, slots.get(slots.size() - 1).end());
        Window later = PeriodFinder.lowest(slots, tomorrow, until, length);
        if (later == null) {
            return charge(Reason.DEADLINE, soon, null, soonEnd);
        }
        double promised = soon.average() - later.average();
        if (promised <= 0) {
            return charge(Reason.CHEAPER_NOW, soon, null, soonEnd);
        }
        double hitRate = 1;
        double saving = promised;
        if (!isPublished(slots, soon) || !isPublished(slots, later)) {
            WaitTable.Step step = table.lookUp(Duration.between(now, until).toMinutes() / 60.0,
                    promised / request.factor());
            hitRate = step.hitRate();
            saving = step.meanSaving() * request.factor();
            if (hitRate < (waitingSince == null ? table.minimumHitRate() : KEEP_WAITING_RATE)) {
                return charge(Reason.NOT_SURE_ENOUGH, soon, hitRate, soonEnd);
            }
        }
        return new Result(new ChargeAdvice(later, null, hitRate, saving, deadline), new State(since, null, null));
    }

    private static Result charge(Reason reason, Window window, @Nullable Double hitRate, Instant until) {
        return new Result(new ChargeAdvice(window, reason, hitRate, null, null), new State(null, until, window));
    }

    private static boolean isPublished(List<Slot> slots, Window window) {
        return slots.stream().filter(slot -> slot.end().isAfter(window.start()) && slot.start().isBefore(window.end()))
                .allMatch(Slot::published);
    }

    private static Instant earlier(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }
}
