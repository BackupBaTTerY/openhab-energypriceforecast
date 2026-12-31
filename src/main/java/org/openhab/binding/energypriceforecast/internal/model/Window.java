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

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * An uninterrupted stretch of time and the average of its values.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record Window(Instant start, Instant end, double average) {

    public boolean contains(Instant time) {
        return !time.isBefore(start) && time.isBefore(end);
    }
}
