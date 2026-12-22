// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;

@OptIn(markerClass = UnstableApi.class)
final class PlaybackLoadPolicy extends DefaultLoadErrorHandlingPolicy {
    static boolean isOriginForbidden(Throwable failure) {
        for (int depth = 0; failure != null && depth < 16; depth++, failure = failure.getCause()) {
            if (failure instanceof HttpDataSource.InvalidResponseCodeException response) {
                return response.responseCode == 403;
            }
        }
        return false;
    }

    @Override public long getRetryDelayMsFor(LoadErrorInfo error) {
        return isOriginForbidden(error.exception) ? C.TIME_UNSET : super.getRetryDelayMsFor(error);
    }

    @Override public FallbackSelection getFallbackSelectionFor(FallbackOptions options, LoadErrorInfo error) {
        // A different delivery location or representation must not override a refusal.
        return isOriginForbidden(error.exception) ? null : super.getFallbackSelectionFor(options, error);
    }
}
