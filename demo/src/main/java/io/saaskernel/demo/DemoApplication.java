package io.saaskernel.demo;

import io.saaskernel.core.metering.CostCalculator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class DemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }

    @Bean
    public CostCalculator costCalculator() {
        return (method, routePattern, planTier) -> {
            if (routePattern == null) {
                return 0L;
            }
            return switch (routePattern) {
                case "/api/wallet" -> 0L;
                case "/api/users" -> 1L;
                case "/api/fail" -> 10L;
                case "/api/reports/heavy" -> 900L;
                default -> 0L;
            };
        };
    }
}