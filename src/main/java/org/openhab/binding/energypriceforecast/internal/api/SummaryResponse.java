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

import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

/**
 * The part of the API's summary the binding reads. Any field may be missing.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
class SummaryResponse {
    @Nullable
    String timezone;
    @Nullable
    Meta meta;
    @Nullable
    Block price;
    @Nullable
    Block co2;
    @Nullable
    Combined combined;
    @SerializedName("hourly_accuracy")
    @Nullable
    Accuracy hourlyAccuracy;
    @SerializedName("cheaper_day_decision")
    @Nullable
    CheaperDay cheaperDay;
    @SerializedName("accuracy_by_day")
    @Nullable
    AccuracyByDay accuracyByDay;
    @Nullable
    Sources source;
    @SerializedName("wait_or_charge")
    @Nullable
    WaitOrCharge waitOrCharge;
    @Nullable
    Assumptions assumptions;
    @Nullable
    Series series;

    static class Meta {
        @Nullable
        String plan;
        @SerializedName("api_key_state")
        @Nullable
        String apiKeyState;
        @SerializedName("allowed_horizon_hours")
        int allowedHours;
    }

    static class Block {
        @Nullable
        String currency;
        @SerializedName("best_window")
        @Nullable
        BestWindow bestWindow;
    }

    static class BestWindow {
        @Nullable
        String start;
        @Nullable
        String end;
        @SerializedName("average_value")
        @Nullable
        Double average;
    }

    static class Combined {
        @SerializedName("score_now")
        @Nullable
        Score scoreNow;
    }

    static class Score {
        @Nullable
        Double score;
    }

    static class Accuracy {
        @SerializedName("mean_abs_error")
        @Nullable
        Double meanError;
    }

    static class CheaperDay {
        @SerializedName("correct_day_share")
        @Nullable
        Double share;
    }

    static class AccuracyByDay {
        @Nullable
        List<@Nullable Day> days;
    }

    static class Day {
        int day;
        @SerializedName("mean_abs_error")
        @Nullable
        Double meanError;
    }

    static class Sources {
        @Nullable
        PriceSource price;
        @Nullable
        PriceSource co2;
    }

    static class PriceSource {
        @SerializedName("issued_at")
        @Nullable
        String issuedAt;
        @SerializedName("published_until")
        @Nullable
        String publishedUntil;
        boolean stale;
        @Nullable
        String notice;
        @SerializedName("day_ahead")
        @Nullable
        DayAhead dayAhead;
        @SerializedName("spike_hint")
        @Nullable
        SpikeHint spikeHint;
    }

    static class DayAhead {
        @Nullable
        String attribution;
    }

    static class SpikeHint {
        @Nullable
        String status;
    }

    static class Assumptions {
        @SerializedName("vat_percent")
        @Nullable
        Double vatPercent;
    }

    static class WaitOrCharge {
        boolean available;
        @Nullable
        String unit;
        @SerializedName("minimum_hit_rate")
        @Nullable
        Double minimumHitRate;
        @Nullable
        List<@Nullable View> views;
    }

    static class View {
        @SerializedName("from_hours")
        @Nullable
        Double fromHours;
        @Nullable
        List<@Nullable Step> steps;
    }

    static class Step {
        @SerializedName("forecast_saving_from")
        @Nullable
        Double from;
        @SerializedName("hit_rate")
        @Nullable
        Double hitRate;
        @SerializedName("mean_saving")
        @Nullable
        Double meanSaving;
    }

    static class Series {
        @Nullable
        List<@Nullable Entry> price;
        @Nullable
        List<@Nullable Entry> co2;
    }

    static class Entry {
        @Nullable
        String start;
        @Nullable
        String end;
        @Nullable
        Double value;
        @SerializedName("value_low")
        @Nullable
        Double low;
        @SerializedName("value_high")
        @Nullable
        Double high;
        @Nullable
        String source;
        @SerializedName("spike_possible")
        boolean spikePossible;
    }
}
