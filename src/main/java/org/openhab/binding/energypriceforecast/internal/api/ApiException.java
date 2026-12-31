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

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * A request that did not lead to usable values.
 *
 * @author Hendrik Soppa - Initial contribution
 */
@NonNullByDefault
public class ApiException extends Exception {
    private static final long serialVersionUID = 1L;

    /** What helps against the failure. */
    public enum Kind {
        /** Trying again soon. */
        TEMPORARY,
        /** Waiting, the daily number of requests is used up. */
        TOO_MANY_REQUESTS,
        /** Changing a setting. */
        CONFIGURATION
    }

    private final Kind kind;

    /**
     * @param message a text key ("@text/...") or a plain text to show at the Thing
     */
    public ApiException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }
}
