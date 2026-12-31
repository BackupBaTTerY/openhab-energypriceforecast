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
import org.openhab.binding.energypriceforecast.internal.api.NewsClient;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.i18n.TimeZoneProvider;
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
 * Creates the handlers of both Things.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
@Component(configurationPid = "binding.energypriceforecast", service = ThingHandlerFactory.class)
public class EnergyPriceForecastHandlerFactory extends BaseThingHandlerFactory {
    private final ApiClient apiClient;
    private final PlanStore planStore;
    private final NewsClient newsClient;
    private final LocaleProvider localeProvider;
    private final TimeZoneProvider timeZoneProvider;

    @Activate
    public EnergyPriceForecastHandlerFactory(final @Reference StorageService storageService,
            final @Reference LocaleProvider localeProvider, final @Reference TimeZoneProvider timeZoneProvider) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        apiClient = new ApiClient(httpClient);
        newsClient = new NewsClient(httpClient);
        this.localeProvider = localeProvider;
        this.timeZoneProvider = timeZoneProvider;
        planStore = new PlanStore(storageService.getStorage("binding.energypriceforecast.plans",
                EnergyPriceForecastHandlerFactory.class.getClassLoader()));
    }

    @Override
    public boolean supportsThingType(ThingTypeUID thingTypeUID) {
        return THING_TYPE_FORECAST.equals(thingTypeUID) || THING_TYPE_NEWS.equals(thingTypeUID);
    }

    @Override
    protected @Nullable ThingHandler createHandler(Thing thing) {
        if (THING_TYPE_FORECAST.equals(thing.getThingTypeUID())) {
            return new EnergyPriceForecastHandler(thing, apiClient, planStore, Clock.systemUTC());
        }
        return THING_TYPE_NEWS.equals(thing.getThingTypeUID())
                ? new NewsHandler(thing, newsClient, localeProvider, timeZoneProvider)
                : null;
    }
}
