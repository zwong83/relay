import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: 'tests',
  workers: 1,
  use: { baseURL: 'http://127.0.0.1:4320', channel: process.env.RELAY_BROWSER || 'chrome' },
  webServer: [
    {
      command:
        'java -jar ../api/target/relay-api-0.1.0-SNAPSHOT.jar --server.port=4321 --spring.datasource.url=jdbc:h2:mem:browser',
      url: 'http://127.0.0.1:4321/api/profiles',
    },
    {
      command: 'npm run dev -- --port 4320',
      env: { RELAY_API: 'http://127.0.0.1:4321' },
      url: 'http://127.0.0.1:4320',
    },
  ],
})
