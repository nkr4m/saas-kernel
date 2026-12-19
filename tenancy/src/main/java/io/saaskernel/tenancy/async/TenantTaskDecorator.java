package io.saaskernel.tenancy.async;

import io.saaskernel.core.context.TenantContext;
import io.saaskernel.core.context.TenantPrincipal;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;
import java.util.Optional;

public class TenantTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        Optional<TenantPrincipal> capturedPrincipal = TenantContext.get();
        Map<String, String> capturedMdc = MDC.getCopyOfContextMap();

        return () -> {
            Optional<TenantPrincipal> previousPrincipal = TenantContext.get();
            Map<String, String> previousMdc = MDC.getCopyOfContextMap();
            try {
                capturedPrincipal.ifPresentOrElse(TenantContext::set, TenantContext::clear);
                if (capturedMdc != null) {
                    MDC.setContextMap(capturedMdc);
                } else {
                    MDC.clear();
                }
                runnable.run();
            } finally {
                previousPrincipal.ifPresentOrElse(TenantContext::set, TenantContext::clear);
                if (previousMdc != null) {
                    MDC.setContextMap(previousMdc);
                } else {
                    MDC.clear();
                }
            }
        };
    }
}