package com.fulfillops.e2e;

import java.io.IOException;
import java.net.ServerSocket;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;

/** The complete backend: real PostgreSQL, Kafka and Redis, plus the six packaged services. */
final class Platform implements AutoCloseable {

    static final String DEMO_PASSWORD = "end-to-end-password";
    private static final int REDIS_PORT = 6379;
    private static final List<String> DATABASE_SERVICES =
            List.of("identity", "catalog", "inventory", "order", "fulfillment");

    private final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
    private final KafkaContainer kafka = new KafkaContainer("apache/kafka-native:3.9.1");
    private final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(REDIS_PORT);
    private final Map<String, ServiceProcess> services = new LinkedHashMap<>();
    private final Map<String, Integer> ports = new HashMap<>();

    void start() throws IOException, SQLException {
        Startables.deepStart(postgres, kafka, redis).join();
        createDatabases();
        for (String service : List.of("identity", "catalog", "inventory", "order", "fulfillment", "gateway")) {
            ports.put(service, freePort());
        }
        DATABASE_SERVICES.forEach(service -> services.put(service,
                new ServiceProcess(service + "-service", ports.get(service), environmentFor(service))));
        services.put("gateway", new ServiceProcess("api-gateway", ports.get("gateway"), commonEnvironment()));
        services.values().forEach(ServiceProcess::start);
        services.values().forEach(ServiceProcess::awaitReady);
    }

    ServiceProcess service(String name) {
        return services.get(name);
    }

    String gatewayUrl() {
        return url("gateway");
    }

    @Override
    public void close() {
        services.values().forEach(ServiceProcess::kill);
        kafka.stop();
        redis.stop();
        postgres.stop();
    }

    private Map<String, String> environmentFor(String service) {
        Map<String, String> environment = commonEnvironment();
        environment.put("DB_HOST", postgres.getHost());
        environment.put("DB_PORT", String.valueOf(postgres.getFirstMappedPort()));
        environment.put("DB_NAME", service + "_db");
        environment.put("DB_USER", postgres.getUsername());
        environment.put("DB_PASSWORD", postgres.getPassword());
        return environment;
    }

    private Map<String, String> commonEnvironment() {
        Map<String, String> environment = new HashMap<>();
        environment.put("KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers());
        environment.put("REDIS_HOST", redis.getHost());
        environment.put("REDIS_PORT", String.valueOf(redis.getMappedPort(REDIS_PORT)));
        environment.put("JWKS_URI", url("identity") + "/.well-known/jwks.json");
        environment.put("CATALOG_BASE_URL", url("catalog"));
        DATABASE_SERVICES.forEach(service -> environment.put(service.toUpperCase() + "_URL", url(service)));
        environment.put("SEED_DEMO_DATA", "true");
        environment.put("DEMO_USER_PASSWORD", DEMO_PASSWORD);
        environment.put("AUTH_RATE_LIMIT_RPS", "100");
        environment.put("AUTH_RATE_LIMIT_BURST", "100");
        environment.put("RATE_LIMIT_RPS", "1000");
        environment.put("RATE_LIMIT_BURST", "1000");
        // Resends quickly, but keeps trying for longer than a service needs to restart.
        environment.put("SAGA_STEP_TIMEOUT", "4s");
        environment.put("SAGA_MAX_ATTEMPTS", "30");
        environment.put("LOG_FORMAT", "");
        return environment;
    }

    private void createDatabases() throws SQLException {
        try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                Statement statement = connection.createStatement()) {
            for (String service : DATABASE_SERVICES) {
                statement.execute("CREATE DATABASE " + service + "_db");
            }
        }
    }

    private String url(String service) {
        return "http://localhost:" + ports.get(service);
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
