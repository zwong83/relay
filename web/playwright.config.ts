import { randomUUID } from 'node:crypto'
import { defineConfig } from '@playwright/test'
export default defineConfig({
  testDir: 'tests',
  workers: 1,
  timeout: 60000,
  use: { baseURL: 'http://127.0.0.1:4320', channel: process.env.RELAY_BROWSER || 'chrome' },
  webServer: [
    {
      command:
        'java -jar ../api/target/relay-api-0.1.0-SNAPSHOT.jar --server.port=4321 --spring.mail.port=4325',
      env: {
        RELAY_CONTENT_KEY: randomUUID(),
        RELAY_RABBITMQ_ENABLED: String(process.env.RELAY_TEST_RABBITMQ === 'yes'),
        SPRING_RABBITMQ_HOST: '127.0.0.1',
        SPRING_RABBITMQ_PORT: '4326',
        SPRING_RABBITMQ_USERNAME: 'relay-it',
        SPRING_RABBITMQ_PASSWORD: 'isolated-ci-only',
        RELAY_RABBITMQ_MANAGEMENT_URL: 'http://127.0.0.1:14326',
        RELAY_HOLIDAYS: '2029-05-01',
        RELAY_INVITES:
          'alex@relay.test,maya@relay.test,noah@relay.test,iris@relay.test,taylor@relay.test,fran@relay.test,liam@relay.test,devon@relay.test,skye@relay.test,jules@relay.test,remy@relay.test,kai@relay.test,alice@relay.test,bruno@relay.test,zoe@relay.test,lin.chen@relay.test,amir@relay.test,anna@relay.test,felix@relay.test,ada@relay.test,ren@relay.test,sol@relay.test,drew@relay.test,sage@relay.test,robin@relay.test',
        SPRING_DATASOURCE_URL:
          process.env.RELAY_TEST_POSTGRES === 'yes'
            ? 'jdbc:postgresql://127.0.0.1:4323/relay_test'
            : 'jdbc:h2:mem:browser;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE',
      },
      port: 4321,
      timeout: 60000,
    },
    {
      command: 'npm run dev -- --port 4320',
      env: { RELAY_API: 'http://127.0.0.1:4321' },
      url: 'http://127.0.0.1:4320',
    },
  ],
})
