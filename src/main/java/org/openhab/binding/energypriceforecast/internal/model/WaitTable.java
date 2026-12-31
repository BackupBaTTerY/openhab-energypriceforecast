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

import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * How often waiting for a cheaper window paid off, and what it really brought. Measured by the API over a year of real
 * prices, in exchange prices.
 *
 * @param unit unit of the savings, e.g. EUR/kWh
 * @param minimumHitRate share of cases from which waiting is worth beginning, 0 to 1
 * @param views by how far the forecast reaches, shortest first
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record WaitTable(String unit, double minimumHitRate, List<View> views) {
    public record View(double fromHours, List<Step> steps) {
    }

    /**
     * @param from saving the forecast promises, at least
     * @param meanSaving what arrived on average
     */
    public record Step(double from, double hitRate, double meanSaving) {
    }

    /** True if every question to {@link #lookUp} has an answer. */
    public boolean isComplete() {
        return !views.isEmpty() && views.get(0).fromHours() <= 24
                && views.stream().allMatch(view -> !view.steps().isEmpty() && view.steps().get(0).from() <= 0);
    }

    public Step lookUp(double hoursAhead, double saving) {
        View view = views.get(0);
        for (View next : views) {
            view = next.fromHours() <= hoursAhead ? next : view;
        }
        Step step = view.steps().get(0);
        for (Step next : view.steps()) {
            step = next.from() <= saving ? next : step;
        }
        return step;
    }
}
