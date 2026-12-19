package io.saaskernel.observability.log;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class CanonicalLogLine {

    private static final ThreadLocal<CanonicalLogLine> CURRENT = new ThreadLocal<>();

    private final Map<String, Object> fields = new LinkedHashMap<>();

    public static CanonicalLogLine init() {
        CanonicalLogLine line = new CanonicalLogLine();
        CURRENT.set(line);
        return line;
    }

    public static CanonicalLogLine current() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }

    public CanonicalLogLine put(String key, Object value) {
        if (value != null) {
            fields.put(key, value);
        }
        return this;
    }

    public CanonicalLogLine productEvent(String eventName, String outcome) {
        put("product_event", eventName);
        put("product_outcome", outcome);
        return this;
    }

    public Map<String, Object> asMap() {
        return Collections.unmodifiableMap(fields);
    }
}