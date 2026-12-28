import { defineConfig } from "@playwright/test";
export default defineConfig({
  testMatch: "**/*.backup.ts",
  use: { channel: "chrome", baseURL: "http://127.0.0.1:18081" },
  webServer: [
    {
      command: "java -jar ../../services/document-service/document-service/target/document-service-0.0.1-SNAPSHOT.jar --server.port=18081 --spring.profiles.active=portal-test",
      url: "http://127.0.0.1:18081",
    },
    {
      command: "java -jar ../../platform/continuity-service/target/continuity-service-0.0.1-SNAPSHOT.jar --server.port=18084 --sync.delay=PT2S",
      url: "http://127.0.0.1:18084/login",
      env: {
        SOURCE_URL: "jdbc:postgresql://127.0.0.1:15432/nexus?currentSchema=nexus_tests&readOnly=true&readOnlyMode=always",
        SPRING_DATASOURCE_URL: "jdbc:postgresql://127.0.0.1:25432/continuity?currentSchema=backup_browser_tests",
        SPRING_FLYWAY_SCHEMAS: "backup_browser_tests",
        SPRING_FLYWAY_DEFAULT_SCHEMA: "backup_browser_tests",
      },
    },
  ],
});
