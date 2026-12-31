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

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * The user's own tariff: (exchange price + surcharge) x (1 + VAT).
 *
 * @param surcharge everything the bill adds per kWh, without VAT
 * @param vatPercent VAT rate in percent
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public record PriceFormula(double surcharge, double vatPercent) {
    public double apply(double spotPrice) {
        return (spotPrice + surcharge) * (1 + vatPercent / 100);
    }
}
