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

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.api.ApiException;
import org.openhab.binding.energypriceforecast.internal.api.NewsClient;
import org.openhab.binding.energypriceforecast.internal.model.NewsItem;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.library.types.DateTimeType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.binding.BaseThingHandler;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.openhab.core.types.State;
import org.openhab.core.types.UnDefType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shows the newest message from energypriceforecast.eu in the language of openHAB.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class NewsHandler extends BaseThingHandler {
    private static final int INTERVAL_MINUTES = 180;

    private final Logger logger = LoggerFactory.getLogger(NewsHandler.class);
    private final NewsClient newsClient;
    private final LocaleProvider localeProvider;
    private final TimeZoneProvider timeZoneProvider;
    private @Nullable ScheduledFuture<?> job;
    private volatile @Nullable NewsItem last;

    public NewsHandler(Thing thing, NewsClient newsClient, LocaleProvider localeProvider,
            TimeZoneProvider timeZoneProvider) {
        super(thing);
        this.newsClient = newsClient;
        this.localeProvider = localeProvider;
        this.timeZoneProvider = timeZoneProvider;
    }

    @Override
    public void initialize() {
        updateStatus(ThingStatus.UNKNOWN);
        job = scheduler.scheduleWithFixedDelay(this::poll, 0, INTERVAL_MINUTES, TimeUnit.MINUTES);
    }

    @Override
    public void dispose() {
        ScheduledFuture<?> running = job;
        if (running != null) {
            running.cancel(true);
            job = null;
        }
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        if (command instanceof RefreshType) {
            // No request: openHAB sends this once per linked item.
            NewsItem news = last;
            if (news != null) {
                send(news);
            }
        }
    }

    private void poll() {
        try {
            NewsItem news = newsClient.fetch(localeProvider.getLocale());
            if (news != null) {
                last = news;
                send(news);
            }
            updateStatus(ThingStatus.ONLINE);
        } catch (ApiException e) {
            // The last message stays.
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            // Without this the job would end for good.
            logger.warn("Unexpected error while updating {}", thing.getUID(), e);
        }
    }

    private void send(NewsItem news) {
        updateState(NEWS_TITLE, text(news.title()));
        updateState(NEWS_SUMMARY, text(news.summary()));
        updateState(NEWS_LINK, text(news.link()));
        updateState(NEWS_DATE, new DateTimeType(news.date().atStartOfDay(timeZoneProvider.getTimeZone())));
    }

    private static State text(@Nullable String text) {
        return text == null || text.isBlank() ? UnDefType.UNDEF : new StringType(text);
    }
}
