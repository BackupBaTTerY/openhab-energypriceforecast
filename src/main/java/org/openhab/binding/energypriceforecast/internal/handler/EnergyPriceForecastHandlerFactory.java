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

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.api.ApiClient;
import org.openhab.core.storage.StorageService;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.binding.BaseThingHandlerFactory;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.thing.binding.ThingHandlerFactory;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * Creates the handler of a forecast Thing.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
@Component(configurationPid = "binding.energypriceforecast", service = ThingHandlerFactory.class)
public class EnergyPriceForecastHandlerFactory extends BaseThingHandlerFactory {
    private final ApiClient apiClient;
    private final PlanStore planStore;

    @Activate
    public EnergyPriceForecastHandlerFactory(final @Reference StorageService storageService) {
        apiClient = new ApiClient(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build());
        planStore = new PlanStore(storageService.getStorage("binding.energypriceforecast.plans",
                EnergyPriceForecastHandlerFactory.class.getClassLoader()));
    }

    @Override
    public boolean supportsThingType(ThingTypeUID thingTypeUID) {
        return THING_TYPE_FORECAST.equals(thingTypeUID);
    }

    @Override
    protected @Nullable ThingHandler createHandler(Thing thing) {
        return THING_TYPE_FORECAST.equals(thing.getThingTypeUID())
                ? new EnergyPriceForecastHandler(thing, apiClient, planStore, Clock.systemUTC())
                : null;
    }
}
