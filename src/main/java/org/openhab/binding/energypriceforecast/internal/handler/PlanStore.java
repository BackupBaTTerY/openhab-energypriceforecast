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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.model.ChargeAdvice;
import org.openhab.binding.energypriceforecast.internal.model.DayWindow;
import org.openhab.binding.energypriceforecast.internal.model.HourPlan;
import org.openhab.binding.energypriceforecast.internal.model.Window;
import org.openhab.core.storage.Storage;

/**
 * Keeps across a restart what was already decided, so a device does not get its hours twice.
 * Everything is one line of text, starting with the settings it was decided with.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class PlanStore {
    private static final String SEPARATOR = ";";
    private static final String NOTHING = "-";

    private final Storage<String> storage;

    public PlanStore(Storage<String> storage) {
        this.storage = storage;
    }

    /** Key, block, settled, average, then start, end and value of every hour. */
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
        String[] parts = parts(name);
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

    public void saveWindow(String name, @Nullable DayWindow window) {
        put(name, window == null ? null : window.key(), window == null ? "" : window.day().toString(),
                window == null ? null : window.window());
    }

    public @Nullable DayWindow loadWindow(String name) {
        String[] parts = parts(name);
        try {
            Window window = parts.length == 5 ? window(parts, 2) : null;
            return window == null ? null : new DayWindow(parts[0], LocalDate.parse(parts[1]), window);
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    public void saveAdvice(String name, @Nullable String key, ChargeAdvice.State state) {
        put(name, key, text(state.waitingSince()) + SEPARATOR + text(state.chargeUntil()), state.window());
    }

    /**
     * @return a fresh start if nothing was kept, or if it was for other settings
     */
    public ChargeAdvice.State loadAdvice(String name, String key) {
        String[] parts = parts(name);
        try {
            if (parts.length == 6 && parts[0].equals(key)) {
                return new ChargeAdvice.State(instant(parts[1]), instant(parts[2]), window(parts, 3));
            }
        } catch (DateTimeException | NumberFormatException e) {
            // unreadable is the same as nothing
        }
        return ChargeAdvice.State.NEW;
    }

    private void put(String name, @Nullable String key, String text, @Nullable Window window) {
        if (key == null) {
            storage.remove(name);
            return;
        }
        storage.put(name, String.join(SEPARATOR, key, text, text(window == null ? null : window.start()),
                text(window == null ? null : window.end()), String.valueOf(window == null ? 0 : window.average())));
    }

    private String[] parts(String name) {
        String text = storage.get(name);
        return text == null ? new String[0] : text.split(SEPARATOR);
    }

    private static @Nullable Window window(String[] parts, int from) {
        Instant start = instant(parts[from]);
        Instant end = instant(parts[from + 1]);
        return start == null || end == null ? null : new Window(start, end, Double.parseDouble(parts[from + 2]));
    }

    private static String text(@Nullable Instant time) {
        return time == null ? NOTHING : time.toString();
    }

    private static @Nullable Instant instant(String text) {
        return NOTHING.equals(text) ? null : Instant.parse(text);
    }
}
