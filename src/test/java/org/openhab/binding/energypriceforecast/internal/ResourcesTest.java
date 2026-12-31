/*
 * Copyright (c) 2026 Hendrik Soppa, energypriceforecast.eu
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.energypriceforecast.internal;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * The XML files, the texts and the code have to use the same names.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class ResourcesTest {
    private static Properties texts(String suffix) throws IOException {
        Properties texts = new Properties();
        texts.load(new StringReader(TestData.read("/OH-INF/i18n/energypriceforecast" + suffix + ".properties")));
        return texts;
    }

    @Test
    void everyTextIsTranslated() throws IOException {
        Properties english = texts("");
        Properties german = texts("_de");
        assertEquals(english.keySet(), german.keySet());
        assertTrue(german.values().stream().noneMatch(text -> String.valueOf(text).isBlank()));
    }

    @Test
    void everyChannelInTheCodeExists() throws IllegalAccessException {
        String things = TestData.read("/OH-INF/thing/thing-types.xml");
        String channels = TestData.read("/OH-INF/thing/channel-types.xml");
        for (Field field : EnergyPriceForecastBindingConstants.class.getFields()) {
            if (!(field.get(null) instanceof String text) || !text.contains("#") && !field.getName().startsWith("GROUP_")) {
                continue;
            }
            String[] name = text.split("#");
            Matcher group = Pattern.compile("<channel-group id=\"" + name[0] + "\" typeId=\"([^\"]+)\"").matcher(things);
            assertTrue(group.find(), text);
            if (name.length > 1) {
                String type = channels.split("<channel-group-type id=\"" + group.group(1) + "\">")[1]
                        .split("</channel-group-type>")[0];
                assertTrue(type.contains("<channel id=\"" + name[1] + "\""), text);
            }
        }
    }

    @Test
    void everyNewsChannelExists() throws IllegalAccessException {
        String news = TestData.read("/OH-INF/thing/thing-types.xml").split("<thing-type id=\"news\">")[1];
        for (Field field : EnergyPriceForecastBindingConstants.class.getFields()) {
            if (field.getName().startsWith("NEWS_")) {
                assertTrue(news.contains("<channel id=\"" + field.get(null) + "\""), field.getName());
            }
        }
    }

    @Test
    void everySettingExists() throws NoSuchFieldException {
        Matcher parameter = Pattern.compile("<parameter name=\"([^\"]+)\"")
                .matcher(TestData.read("/OH-INF/thing/thing-types.xml"));
        int count = 0;
        while (parameter.find()) {
            assertNotNull(EnergyPriceForecastConfiguration.class.getField(parameter.group(1)));
            count++;
        }
        assertEquals(EnergyPriceForecastConfiguration.class.getFields().length - 3, count);
    }
}
