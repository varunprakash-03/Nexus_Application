package com.chaosmind.document;

import java.util.Map;
import java.util.UUID;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

// One pair per Surefire JVM so Spring's cached contexts never point at stopped containers.
// Testcontainers' resource reaper removes both containers after the JVM exits.
abstract class IntegrationEnvironment {
    private static final Map<String, String> PASSWORDS = Map.of(
            "employee", UUID.randomUUID().toString(),
            "manager", UUID.randomUUID().toString());
    private static final String STORAGE_SECRET = UUID.randomUUID().toString();
    private static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17")
            .withPassword(UUID.randomUUID().toString());
    private static final GenericContainer<?> OBJECTS = new GenericContainer<>("chrislusf/seaweedfs:4.59")
            .withCommand("mini", "-dir=/data", "-ip.bind=0.0.0.0")
            .withEnv("AWS_ACCESS_KEY_ID", "nexus")
            .withEnv("AWS_SECRET_ACCESS_KEY", STORAGE_SECRET)
            .withEnv("S3_BUCKET", "documents")
            .withExposedPorts(8333);

    static {
        DATABASE.start();
        OBJECTS.start();
    }

    static String passwordFor(String account) {
        return PASSWORDS.get(account);
    }

    @DynamicPropertySource
    static void testProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("storage.endpoint", () -> "http://" + OBJECTS.getHost() + ":" + OBJECTS.getMappedPort(8333));
        properties.add("storage.bucket", () -> "documents");
        properties.add("storage.secret", () -> STORAGE_SECRET);
        properties.add("storage.cleanup-enabled", () -> false);
        properties.add("CM_EMPLOYEE_PASSWORD", () -> passwordFor("employee"));
        properties.add("CM_MANAGER_PASSWORD", () -> passwordFor("manager"));
    }
}
