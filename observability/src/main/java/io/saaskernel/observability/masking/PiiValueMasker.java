package io.saaskernel.observability.masking;

import com.fasterxml.jackson.core.JsonStreamContext;
import net.logstash.logback.mask.ValueMasker;

import java.util.Set;
import java.util.regex.Pattern;

public class PiiValueMasker implements ValueMasker {

    private static final String REDACTED = "[REDACTED]";
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwd", "secret", "token", "authorization", "api_key", "apikey", "credit_card"
    );
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9\\-._~+/]+=*");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    @Override
    public Object mask(JsonStreamContext context, Object value) {
        if (value == null) {
            return null;
        }
        String fieldName = context != null ? context.getCurrentName() : null;
        if (fieldName != null && SENSITIVE_KEYS.contains(fieldName.toLowerCase())) {
            return REDACTED;
        }
        if (value instanceof CharSequence cs) {
            String str = cs.toString();
            str = BEARER_PATTERN.matcher(str).replaceAll("Bearer " + REDACTED);
            str = EMAIL_PATTERN.matcher(str).replaceAll(REDACTED);
            return str;
        }
        return value;
    }
}