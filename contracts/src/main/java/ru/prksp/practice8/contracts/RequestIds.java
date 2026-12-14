package ru.prksp.practice8.contracts;

import java.util.UUID;
import java.util.regex.Pattern;

public final class RequestIds {
    public static final String HEADER = "X-Request-ID";
    private static final Pattern VALID = Pattern.compile("[a-zA-Z0-9._-]{1,80}");

    private RequestIds() {
    }

    public static String normalize(String value) {
        return value != null && VALID.matcher(value).matches() ? value : UUID.randomUUID().toString();
    }
}
