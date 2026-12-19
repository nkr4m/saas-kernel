package io.saaskernel.demo;

import io.saaskernel.core.context.TenantContext;
import io.saaskernel.core.context.TenantPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class DemoController {

    private final JdbcClient jdbc;

    public DemoController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/users")
    public List<?> listUsers() {
        return jdbc.sql("SELECT id, tenant_id, email, full_name FROM users ORDER BY email")
                .query()
                .listOfRows();
    }

    @GetMapping("/wallet")
    public List<?> getWallet() {
        return jdbc.sql("SELECT tenant_id, balance_cu, last_ledger_at FROM tenant_wallets")
                .query()
                .listOfRows();
    }

    @PostMapping("/reports/heavy")
    public ResponseEntity<?> runHeavyReport() {
        String tenantId = TenantContext.get().map(TenantPrincipal::tenantId).orElse("unknown");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("status", "created", "tenantId", tenantId, "creditsCharged", 900));
    }

    @GetMapping("/fail")
    public Map<String, Object> simulateFailure() {
        throw new IllegalStateException("Simulated downstream 500 error");
    }
}