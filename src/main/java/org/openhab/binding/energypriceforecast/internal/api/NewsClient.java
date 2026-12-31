/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal.api;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.api.ApiException.Kind;
import org.openhab.binding.energypriceforecast.internal.model.NewsItem;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

/**
 * Reads the update notes of energypriceforecast.eu, one small file per language.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class NewsClient {
    private static final String DEFAULT_URL = "https://energypriceforecast.eu";
    /** For tests against another server. */
    private static final String URL_PROPERTY = "energypriceforecast.site";
    private static final int SCHEMA = 1;
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final Set<String> LANGUAGES = Set.of("de", "nl", "fr", "en", "da", "nb", "cs", "sv", "fi", "pl",
            "es", "pt", "el", "bg", "it");

    private final Gson gson = new Gson();
    private final HttpClient httpClient;

    static class Feed {
        int schema;
        @Nullable
        List<@Nullable Item> items;
    }

    static class Item {
        @Nullable
        String date;
        @Nullable
        String title;
        @Nullable
        String summary;
        @Nullable
        String url;
    }

    public NewsClient(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * @return the newest message, null if there is none
     */
    public @Nullable NewsItem fetch(Locale locale) throws ApiException, InterruptedException {
        URI uri = URI.create(
                System.getProperty(URL_PROPERTY, DEFAULT_URL) + "/updates/" + language(locale) + ".json");
        try {
            HttpResponse<String> response = httpClient.send(
                    HttpRequest.newBuilder(uri).timeout(TIMEOUT).header("Accept", "application/json").build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new ApiException(Kind.TEMPORARY, "@text/error.status [\"" + response.statusCode() + "\"]");
            }
            return newest(response.body());
        } catch (IOException e) {
            throw new ApiException(Kind.TEMPORARY, "@text/error.unreachable");
        }
    }

    static String language(Locale locale) {
        String language = locale.getLanguage();
        if ("no".equals(language) || "nn".equals(language)) {
            return "nb";
        }
        return LANGUAGES.contains(language) ? language : "en";
    }

    @Nullable
    NewsItem newest(String json) throws ApiException {
        Feed feed;
        try {
            feed = gson.fromJson(json, Feed.class);
        } catch (JsonParseException e) {
            throw unreadable();
        }
        List<@Nullable Item> items = feed == null ? null : feed.items;
        // A format this version does not know is an error, not something to guess at.
        if (feed == null || feed.schema != SCHEMA || items == null) {
            throw unreadable();
        }
        NewsItem newest = null;
        for (Item item : items) {
            LocalDate date = item == null ? null : date(item.date);
            String title = item == null ? null : item.title;
            if (item != null && date != null && title != null && !title.isBlank()
                    && (newest == null || date.isAfter(newest.date()))) {
                newest = new NewsItem(date, title.trim(), item.summary, item.url);
            }
        }
        return newest;
    }

    private static @Nullable LocalDate date(@Nullable String text) {
        try {
            return text == null ? null : LocalDate.parse(text);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static ApiException unreadable() {
        return new ApiException(Kind.TEMPORARY, "@text/error.news-unreadable");
    }
}
