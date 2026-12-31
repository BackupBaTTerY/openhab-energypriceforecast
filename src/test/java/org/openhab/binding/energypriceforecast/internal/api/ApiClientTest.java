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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.binding.energypriceforecast.internal.EnergyPriceForecastConfiguration;
import org.openhab.binding.energypriceforecast.internal.TestData;
import org.openhab.binding.energypriceforecast.internal.api.ApiException.Kind;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Real requests against a server on this machine.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class ApiClientTest {
    private final ApiClient client = new ApiClient(HttpClient.newHttpClient());
    private final EnergyPriceForecastConfiguration config = new EnergyPriceForecastConfiguration();
    private @NonNullByDefault({}) HttpServer server;
    private int status = 200;
    private String body = "";
    private boolean zipped;
    private String path = "";
    private String authorization = "";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::answer);
        server.start();
        System.setProperty("energypriceforecast.url", "http://127.0.0.1:" + server.getAddress().getPort());
        config.market = "DE";
    }

    @AfterEach
    void stop() {
        System.clearProperty("energypriceforecast.url");
        server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException {
        path = exchange.getRequestURI().getPath();
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        authorization = header == null ? "" : header;
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (zipped) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
                gzip.write(bytes);
            }
            bytes = out.toByteArray();
            exchange.getResponseHeaders().add("Content-Encoding", "gzip");
        }
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private ApiException refused(int code, String text) {
        status = code;
        body = text;
        return assertThrows(ApiException.class, () -> client.fetch(config, false));
    }

    @Test
    void readsPlainAndZippedAnswers() throws Exception {
        body = TestData.summary();
        assertEquals(126, client.fetch(config, false).prices().size());
        assertEquals("/api/v2/openhab/summary", path);
        assertEquals("", authorization);
        zipped = true;
        config.apiKey = " secret ";
        assertEquals(126, client.fetch(config, false).prices().size());
        assertEquals("Bearer secret", authorization);
    }

    @Test
    void saysWhatHelps() {
        ApiException wrongMarket = refused(400, "{\"detail\":\"Unknown market.\"}");
        assertEquals(Kind.CONFIGURATION, wrongMarket.getKind());
        assertEquals("Unknown market.", wrongMarket.getMessage());
        assertEquals("@text/error.status [\"400\"]", refused(400, "<html>").getMessage());
        assertEquals(Kind.TOO_MANY_REQUESTS, refused(429, "").getKind());
        assertEquals(Kind.TEMPORARY, refused(503, "").getKind());
        assertEquals("@text/error.status [\"404\"]", refused(404, "Not found").getMessage());
        server.stop(0);
        assertEquals("@text/error.unreachable",
                assertThrows(ApiException.class, () -> client.fetch(config, false)).getMessage());
    }
}
