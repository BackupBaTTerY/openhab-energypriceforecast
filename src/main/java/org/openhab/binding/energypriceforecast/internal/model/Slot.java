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

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * One value of a price or CO2 series and the time it holds for.
 *
 * @param low lower end of the range the real price is expected in, null where there is none
 * @param high upper end of that range
 * @param published true for a published exchange price, false for a forecast
 * @param spikePossible true where the forecast warns of a price spike
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record Slot(Instant start, Instant end, double value, @Nullable Double low, @Nullable Double high,
        boolean published, boolean spikePossible) {

    public boolean contains(Instant time) {
        return !time.isBefore(start) && time.isBefore(end);
    }

    public static Optional<Slot> at(List<Slot> slots, Instant time) {
        return slots.stream().filter(slot -> slot.contains(time)).findFirst();
    }
}
