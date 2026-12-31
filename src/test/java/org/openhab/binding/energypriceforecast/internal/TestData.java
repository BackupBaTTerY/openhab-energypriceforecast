/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * A real answer of the API for Germany, asked for without a key.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class TestData {
    /** When the answer was given. */
    public static final Instant NOW = Instant.parse("2026-12-22T21:14:03Z");

    public static String summary() {
        return read("/summary_de.json");
    }

    /** The same with the figures for "charge or wait". */
    public static String summaryWithTable() {
        return summary().replaceFirst("\\{", """
                {"wait_or_charge": {"available": true, "unit": "EUR/kWh", "minimum_hit_rate": 0.75, "views": [
                {"from_hours": 0, "steps": [
                {"forecast_saving_from": 0, "hit_rate": 0.47, "mean_saving": -0.0024},
                {"forecast_saving_from": 0.005, "hit_rate": 0.81, "mean_saving": 0.0259}]}]},""");
    }

    public static String read(String name) {
        try (InputStream in = Objects.requireNonNull(TestData.class.getResourceAsStream(name))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
