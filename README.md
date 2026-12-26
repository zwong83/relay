# Relay

A local messaging sandbox built with React, Java and Elixir. Try a direct conversation in two browser tabs, switch between fictional profiles and reopen the thread after a restart.

**Local development only.** Anyone who can reach the sandbox can select any demo profile and see its history. There is no account authentication. Use fictional text and keep all services on loopback. Do not expose them through a tunnel or deploy this build publicly.

## Run locally

Use JDK 21, Maven 3.9+, Node.js 22.15+ and Docker Compose. Run the following from the repository root.

1. Start live updates with `docker compose up -d --build`.
2. Build the API with `mvn -f api/pom.xml package`, then run `java -jar api/target/relay-api-0.1.0-SNAPSHOT.jar` in the same terminal.
3. In another terminal, run `cd web`, `npm ci` and `npm run dev`.
4. Open [Relay](http://127.0.0.1:4310) in two tabs. Keep Alex in one. In the other, use **Demo profile** to switch to Maya. On a small screen, open the menu first.

Alex and Maya are already connected. For the contact request flow, choose Iris, select **Add contact** and enter `noah`. In a second tab choose Noah, open **Requests** and accept.

Stop the foreground processes with Ctrl+C and run `docker compose down` from the repository root. Local history stays in the ignored `data/` folder relative to the API working directory.

## What works

- Direct messages with persistent history, private unread positions and per-tab drafts
- Contact requests, consent, cancellation, decline, removal and blocking
- Retry of an uncertain submission without duplicate messages
- Live updates with periodic refresh if the event service is unavailable
- Responsive layouts with browser navigation controls inside the app

## Components

| Directory | Role | Local port |
| --- | --- | --- |
| `web/` | React and TypeScript client with a Vite development proxy | 4310 |
| `api/` | Spring Boot and JDBC. A file-backed H2 database stores demo conversations, contact state and read positions. | 4311 |
| `realtime/` | Elixir, Bandit and Plug. Server-sent events signal a refresh after a committed change. Only opaque topics pass through this service. | 4312 |

This first increment loads demo histories in full and uses a fixed set of participants. Registration, email verification, groups, production access controls, moderation, calling, screen sharing and external integrations are outside this build.

## Verify

- Run `mvn -f api/pom.xml package` for the API tests and executable jar.
- In `web/`, run `npm run build` for TypeScript checks and a production asset build.
- With the Elixir service running and the jar built, run `npm test` in `web/`. Playwright uses installed Google Chrome by default and launches an isolated in-memory API and web client on ports 4321 and 4320. The browser tests leave local conversations untouched.
