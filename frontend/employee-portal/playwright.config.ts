import { defineConfig } from '@playwright/test'
const baseURL = 'http://127.0.0.1:18081'
export default defineConfig({
  use: {baseURL},
  webServer: {
    command: 'java -jar ../../services/document-service/document-service/target/document-service-0.0.1-SNAPSHOT.jar --server.port=18081 --spring.profiles.active=portal-test',
    url: baseURL,
    reuseExistingServer: false
  }
})
