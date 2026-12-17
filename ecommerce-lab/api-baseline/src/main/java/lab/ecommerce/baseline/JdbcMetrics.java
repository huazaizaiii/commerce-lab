package lab.ecommerce.baseline;

import com.zaxxer.hikari.HikariDataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Locale;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class JdbcMetrics {
    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    TimedPool dataSource(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(TimedPool.class).build();
    }

    public static class TimedPool extends HikariDataSource {
        @Override
        public Connection getConnection() throws SQLException {
            var stages = RequestStages.current();
            if (stages == null) return super.getConnection();
            Connection connection;
            try {
                connection = stages.jdbc("acquire", super::getConnection);
            } catch (SQLException | RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new SQLException(e);
            }
            // Keep pool lifecycle and transaction management on the original connection.
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        if (method.getName().equals("equals")) return proxy == args[0];
                        Object value = invoke(connection, method, args);
                        if (!method.getName().equals("prepareStatement")) return value;
                        String sql = ((String) args[0]).stripLeading().toUpperCase(Locale.ROOT);
                        String stage = sql.startsWith("SELECT COUNT(") ? "count"
                                : sql.contains(" OFFSET ") ? "page" : "sql";
                        return Proxy.newProxyInstance(getClass().getClassLoader(),
                                new Class<?>[]{PreparedStatement.class}, (statement, call, params) -> {
                                    if (call.getName().equals("equals")) return statement == params[0];
                                    if (call.getName().startsWith("execute")) {
                                        return stages.jdbc(stage, () -> invoke(value, call, params));
                                    }
                                    return invoke(value, call, params);
                                });
                    });
        }
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
