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
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.energypriceforecast.internal.EnergyPriceForecastConfiguration;
import org.openhab.binding.energypriceforecast.internal.api.ApiException.Kind;
import org.openhab.binding.energypriceforecast.internal.model.Forecast;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

/**
 * Asks api.energypriceforecast.eu. One request brings prices, CO2, best windows and quality figures.
 *
 * This uses the HTTP client of Java, not the one openHAB shares: the shared one changed its package names between
 * openHAB 5.0 and 5.3, and one file of this binding has to run on all of them.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class ApiClient {
    private static final String DEFAULT_URL = "https://api.energypriceforecast.eu";
    /** For tests against another server. */
    private static final String URL_PROPERTY = "energypriceforecast.url";
    private static final int MAX_HOURS = 240;
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final Logger logger = LoggerFactory.getLogger(ApiClient.class);
    private final Gson gson = new Gson();
    private final ForecastParser parser = new ForecastParser();
    private final HttpClient httpClient;
    private final String userAgent;

    static class ErrorResponse {
        @Nullable
        String detail;
    }

    public ApiClient(HttpClient httpClient) {
        this.httpClient = httpClient;
        Bundle bundle = FrameworkUtil.getBundle(ApiClient.class);
        userAgent = "openHAB-energypriceforecast/" + (bundle == null ? "dev" : bundle.getVersion().toString());
    }

    /**
     * @param estimate true for the API's estimate of the household price, false for the exchange price
     */
    public Forecast fetch(EnergyPriceForecastConfiguration config, boolean estimate)
            throws ApiException, InterruptedException {
        URI uri = URI.create(System.getProperty(URL_PROPERTY, DEFAULT_URL) + "/api/v2/openhab/summary?"
                + query(config, estimate));
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).header("Accept", "application/json")
                .header("Accept-Encoding", "gzip").header("User-Agent", userAgent);
        if (!config.apiKey.isBlank()) {
            request.header("Authorization", "Bearer " + config.apiKey.trim());
        }
        logger.debug("Request: {}", uri);
        try {
            HttpResponse<InputStream> response = httpClient.send(request.build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            String body = read(response);
            logger.debug("Answer: HTTP {}, {} characters", response.statusCode(), body.length());
            if (response.statusCode() != 200) {
                throw refusal(response.statusCode(), body);
            }
            return parser.parse(body);
        } catch (HttpTimeoutException e) {
            throw new ApiException(Kind.TEMPORARY, "@text/error.timeout");
        } catch (IOException e) {
            logger.debug("Request failed", e);
            throw new ApiException(Kind.TEMPORARY, "@text/error.unreachable");
        }
    }

    static String query(EnergyPriceForecastConfiguration config, boolean estimate) {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("country", config.market);
        // Always everything there is: the API cuts the prices to what the key allows, and CO2 is free for all days.
        parameters.put("hours", String.valueOf(MAX_HOURS));
        parameters.put("window_hours", String.valueOf(config.windowHours));
        parameters.put("resolution", config.isHourly() ? "hourly" : "15m");
        parameters.put("include_series", "true");
        if (estimate) {
            parameters.put("price_mode", "retail");
            if (!config.postalCode.isBlank()) {
                parameters.put("plz", config.postalCode.trim());
            }
        }
        return parameters.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static String read(HttpResponse<InputStream> response) throws IOException {
        boolean zipped = "gzip".equalsIgnoreCase(response.headers().firstValue("Content-Encoding").orElse(""));
        try (InputStream raw = response.body(); InputStream in = zipped ? new GZIPInputStream(raw) : raw) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private ApiException refusal(int status, String body) {
        return switch (status) {
            // The API says in words what is wrong, e.g. which markets there are.
            case 400 -> new ApiException(Kind.CONFIGURATION, detail(body));
            case 429 -> new ApiException(Kind.TOO_MANY_REQUESTS, "@text/error.too-many-requests");
            default -> new ApiException(Kind.TEMPORARY, "@text/error.status [\"" + status + "\"]");
        };
    }

    private String detail(String body) {
        try {
            ErrorResponse error = gson.fromJson(body, ErrorResponse.class);
            String detail = error == null ? null : error.detail;
            if (detail != null && !detail.isBlank()) {
                return detail;
            }
        } catch (JsonParseException e) {
            // no explanation then
        }
        return "@text/error.status [\"400\"]";
    }
}
