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

import static org.junit.jupiter.api.Assertions.*;

import java.net.http.HttpClient;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.binding.energypriceforecast.internal.model.NewsItem;

/**
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class NewsClientTest {
    private final NewsClient client = new NewsClient(HttpClient.newHttpClient());

    @Test
    void takesTheNewestCompleteMessage() throws ApiException {
        NewsItem news = Objects.requireNonNull(client.newest("""
                {"schema": 1, "items": [
                  {"date": "2026-11-21", "title": "Old"},
                  {"date": "2026-12-15", "title": "New", "summary": "Text", "url": "https://example.org", "details": []},
                  {"date": "2026-12-15", "title": "Same day, further down"},
                  {"date": "soon", "title": "No date"},
                  {"date": "2026-12-20", "title": " "}, null]}"""));
        assertEquals(new NewsItem(LocalDate.of(2026, 12, 15), "New", "Text", "https://example.org"), news);
        assertNull(client.newest("{\"schema\": 1, \"items\": []}"));
    }

    @Test
    void doesNotGuessAtAnotherFormat() {
        for (String text : new String[] { "", "<html>", "[]", "{}", "{\"schema\": 2, \"items\": []}" }) {
            assertThrows(ApiException.class, () -> client.newest(text), text);
        }
    }

    @Test
    void asksInTheLanguageOfOpenhab() {
        assertEquals("de", NewsClient.language(Locale.GERMANY));
        assertEquals("nb", NewsClient.language(Locale.forLanguageTag("nn-NO")));
        assertEquals("en", NewsClient.language(Locale.JAPAN));
    }
}
