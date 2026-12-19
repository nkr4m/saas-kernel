package io.saaskernel.tenancy.persistence;

import io.saaskernel.core.context.TenantContext;
import io.saaskernel.core.context.TenantPrincipal;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Optional;
import java.util.logging.Logger;

public class TenantAwareDataSource implements DataSource {

    private final DataSource delegate;

    public TenantAwareDataSource(DataSource delegate) {
        this.delegate = delegate;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return scopeAndWrap(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return scopeAndWrap(delegate.getConnection(username, password));
    }

    private Connection scopeAndWrap(Connection raw) throws SQLException {
        Optional<TenantPrincipal> principal = TenantContext.get();
        if (principal.isPresent()) {
            try (PreparedStatement ps = raw.prepareStatement(
                    "SELECT set_config('app.current_tenant', ?, false)")) {
                ps.setString(1, principal.get().tenantId());
                ps.execute();
            } catch (SQLException ex) {
                try {
                    raw.close();
                } catch (SQLException closeEx) {
                    ex.addSuppressed(closeEx);
                }
                throw ex;
            }
        }

        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("equals".equals(name)) {
                        return args != null && args.length == 1 && proxy == args[0];
                    }
                    if ("hashCode".equals(name)) {
                        return System.identityHashCode(proxy);
                    }
                    if ("close".equals(name)) {
                        try {
                            if (!raw.isClosed()) {
                                try (Statement stmt = raw.createStatement()) {
                                    stmt.execute("RESET app.current_tenant");
                                } catch (SQLException ignored) {
                                    // Connection may already be broken; proceed to close()
                                }
                            }
                        } finally {
                            raw.close();
                        }
                        return null;
                    }
                    try {
                        return method.invoke(raw, args);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                }
        );
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return delegate.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        delegate.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        delegate.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return delegate.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return delegate.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        return delegate.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return iface.isInstance(this) || delegate.isWrapperFor(iface);
    }
}