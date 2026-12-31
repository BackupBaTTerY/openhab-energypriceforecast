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

import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.model.HourPlan;
import org.openhab.binding.energypriceforecast.internal.model.Window;
import org.openhab.core.storage.Storage;

/**
 * Keeps the plan of the running block across a restart, so a device does not get its hours twice.
 * A plan is one line of text: key, block, settled, average, then start, end and value of every hour.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class PlanStore {
    private static final String SEPARATOR = ";";

    private final Storage<String> storage;

    public PlanStore(Storage<String> storage) {
        this.storage = storage;
    }

    public void save(String name, @Nullable HourPlan plan) {
        if (plan == null) {
            storage.remove(name);
            return;
        }
        List<String> parts = new ArrayList<>(List.of(plan.key(), plan.blockStart().toString(),
                plan.blockEnd().toString(), String.valueOf(plan.settled()), String.valueOf(plan.blockAverage())));
        for (Window hour : plan.hours()) {
            parts.addAll(
                    List.of(hour.start().toString(), hour.end().toString(), String.valueOf(hour.average())));
        }
        storage.put(name, String.join(SEPARATOR, parts));
    }

    /**
     * @return null for anything that is not a complete plan
     */
    public @Nullable HourPlan load(String name) {
        String text = storage.get(name);
        String[] parts = text == null ? new String[0] : text.split(SEPARATOR);
        if (parts.length < 8 || (parts.length - 5) % 3 != 0) {
            return null;
        }
        try {
            List<Window> hours = new ArrayList<>();
            for (int i = 5; i < parts.length; i += 3) {
                hours.add(new Window(Instant.parse(parts[i]), Instant.parse(parts[i + 1]),
                        Double.parseDouble(parts[i + 2])));
            }
            return new HourPlan(parts[0], Instant.parse(parts[1]), Instant.parse(parts[2]),
                    Boolean.parseBoolean(parts[3]), Double.parseDouble(parts[4]), List.copyOf(hours));
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }
}
