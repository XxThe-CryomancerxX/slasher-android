package com.slasher.app;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class HostedAccountOrigin {
    private static final Pattern PYTHON_ANYWHERE = Pattern.compile(
            "(https://[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.eu)?\\.pythonanywhere\\.com)/?");

    private HostedAccountOrigin() {}

    static String normalize(String value) {
        Matcher match = PYTHON_ANYWHERE.matcher(value.trim().toLowerCase(Locale.ROOT));
        return match.matches() ? match.group(1) : null;
    }
}
