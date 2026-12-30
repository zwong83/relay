# Relay

An invite-based messaging app built with React, Java and Elixir. Relay supports direct conversations, public and private groups, file sharing, browser calls and account support workflows.

## Features

- Email-verified registration, password sign-in and reset, profile editing, device sessions and session revocation
- Contact requests, acceptance, cancellation, decline, removal and blocking
- Persistent direct and group messages, paginated history, individual read positions and per-tab drafts
- [Notification studio and publishing API](notifications.md) for read-only app conversations with custom profiles, standard cards, previews, mute and pin
- Retry of an uncertain submission without duplicate messages
- Message replies, edits, recall for everyone, forwarding, copying and multiple selection
- Emoji in messages, reusable custom word badges and live reactions with counts and names
- Private message pins and deletion for yourself, independent of conversation pins
- Persistent image previews and downloadable file and folder attachments (up to 100 files, 10 MB per file and 25 MB per message)
- Group photos, invitation links and cards, join requests, membership-scoped history, ownership transfers and read-only archives
- Personal calendars with busy-only contact availability, meeting invitations, conflict warnings and in-app reminders
- Live updates, typing indicators and polling when the event service is unavailable
- One-to-one voice/video calls, microphone and camera controls, and screen sharing through WebRTC
- DevFlow issue links and explicitly shared issue snapshots rendered as message cards
- Reports, appeals, privacy requests, lost-email recovery and group succession requests, with an assigned reviewer queue and audit trail
- Responsive conversation navigation, search and filters, focus mode, and persistent light/dark themes

## Architecture

| Component | Role | Local endpoint |
| --- | --- | --- |
| [`web/`](web/) | React 19, TypeScript and Vite; Caddy serves built assets in Docker and proxies API requests and event streams. | `http://127.0.0.1:4310` |
| [`api/`](api/) | Java 21, Spring Boot 3.5 and MyBatis for authentication, access rules, messaging, groups, call signaling, support and scheduled retention. | `127.0.0.1:4311` on the host, internal in the full Docker stack |
| [`realtime/`](realtime/) | Elixir 1.18, Bandit and Plug; server-sent refresh and typing signals on opaque topics. | `127.0.0.1:4312` |
| PostgreSQL 16 | Persistent accounts, sessions, contacts, conversations, attachments, read positions and support records. | `127.0.0.1:4313` |
| Mailpit | Local verification and support email capture. | Web inbox: `http://127.0.0.1:4314`; SMTP: `127.0.0.1:4315` |
| [`ops/`](ops/) | Hosted PostgreSQL role setup, pgBackRest backups, restore rehearsals and a disposable load verification script. | Internal services |

The browser reads an inbox snapshot from the API. After a database transaction commits, the API signals affected users through the Elixir service; browsers then fetch updated data. The event service receives no message content. The client also refreshes every 15 seconds while live updates are connected, or every 3 seconds otherwise.

Each inbox thread includes its latest 50 messages; older history is loaded in pages of 50. A group member can read messages sent after the start of their current membership period. Leaving or removal ends access, and rejoining starts a new period.

The API encrypts message bodies, notification layouts and delivery snapshots, attachment contents, reaction text, saved emoji text, and support evidence and outcomes before database storage using `RELAY_CONTENT_KEY`. The API needs the same key after every restart to read that content. Call media travels between browsers. The API keeps call signaling and typing presence in memory. Calls currently use no configured STUN/TURN servers, so connectivity depends on the browsers' network paths.

### App notifications

[RabbitMQ](rabbitmq.md) is enabled by default for asynchronous publishing from any AMQP 0-9-1 client. Creating an application in Notification studio automatically provisions a dedicated exchange, binding and write-only account. HTTP remains available for synchronous delivery. Both paths use the same notification JSON, recipient rules and event IDs.

The [Relay Java SDK](sdk/java/README.md) supports HTTP for synchronous receipts and [RabbitMQ](sdk/java/README.md#publish-through-rabbitmq) for asynchronous delivery. Both transports support the [optional JDBC outbox](sdk/java/README.md#optional-outbox) for durable retries, failure tracking and manual retry in the same `app.relay:relay-java` dependency.

As a reviewer, open **Account settings → Notification studio** and enter an application name. Relay generates a permanent ID such as `release-monitor-000001` using the name and a shared Base36 sequence. Under **Access**, save the one-time RabbitMQ password and wait for **Ready**. Issue a separate token here if using HTTP. Keep **Standard card** selected, set the channel picture, name and description in **Profile**, then select **Save channel**. **API JSON** shows the card and a sample request with the generated channel ID.

To share an application, select **Maintainers**, enter an existing Relay username and choose **Add maintainer**. Maintainers can create and edit the application's channels and templates. Reviewers manage the team and API tokens.

A channel appears with the first message delivered to a recipient. Recipients can read, pin or mute it. Muting hides previews and keeps unread counts. Send `channelId`, `recipientId`, `eventId` and `title` to `POST /api/v1/notifications`. Use `recipientId` for a single active Relay username or replace it with `recipientIds` for a batch of up to 100. Relay logs skipped entries and returns receipts for the valid users. The [publishing guide](notifications.md) covers optional card details, authentication and compatibility with existing templates.

### Java API layout

Start with the feature under [`app.relay`](api/src/main/java/app/relay). For example, sending a message follows this path through [`chat`](api/src/main/java/app/relay/chat).

```text
controller/ChatController
  → application/service/ChatService → application/service/impl/ChatServiceImpl
    → domain/repository/ChatRepository
      → infrastructure/repository/impl/ChatRepositoryImpl
        → infrastructure/mapper/ChatMapper → resources/mapper/chat/ChatMapper.xml
```

Controllers bind HTTP input and format responses. Services own authorization, business rules and transaction boundaries. Repository interfaces describe the operations a feature needs. Their implementations call MyBatis mappers, with parameterized SQL in [`resources/mapper/<feature>`](api/src/main/resources/mapper). Keep feature records under `model/record` and expose narrow interfaces under `api` for other features, such as [`MeetingQueries`](api/src/main/java/app/relay/calendar/api/MeetingQueries.java) for the chat inbox.

The inbox uses repeatable-read isolation. Write operations acquire row locks inside the service transaction. The [live update adapter](api/src/main/java/app/relay/updates/infrastructure/HttpLiveUpdates.java) sends signals after commit. [ArchitectureTest](api/src/test/java/app/relay/ArchitectureTest.java) checks constructor dependencies and the correspondence between mapper methods and XML statements.

## Calendars and meetings

Open **Calendar** to see your month. Tap an event for details or tap a date with events to scroll through its agenda. **View timeline** opens that day's time slots. Empty dates open the timeline directly. In **Day** or **Week**, select an empty half-hour slot to open the editor with the date and time filled in. You can adjust both times or use **New event** to schedule a meeting, record leave, add a holiday or block time for another activity.

New events must start today or later in your browser's time zone. You can still view past events and choose any time today.

Open **Meetings** from the main navigation to see meetings you organize or accept. Ongoing meetings appear first, followed by upcoming meetings grouped by local date with countdowns. Select a title for details. **Join** is available from the scheduled start until the end. **History** lists past meetings, newest first.

Choose **New meeting** to schedule directly, or use **New event** in Calendar. Both share the same schedule. Open **Invitations** in Meetings or Calendar to accept, ignore or reject an invitation. The Meetings button shows a red count for pending invitations, a green dot while a meeting is in progress and a bell when a meeting reminder is due. The bell follows the alert time chosen for each meeting.

Online meetings open a voice room with your microphone off. Choose **Unmute** to speak. In-person meetings show the room name and who has joined, without requesting microphone access. **Leave** exits the room without cancelling the meeting. Attendance is temporary. The API keeps the roster and signaling in memory, and browsers connect directly to each other for audio. As with direct calls, connectivity depends on network paths. Large rooms need more bandwidth because each browser connects to every other participant.

Choose a connected contact and a date to compare your schedules side by side. Select a start time to check for conflicts, then choose **Create** to open the editor with that contact added. The server returns only merged **Busy** intervals for the contact, clipped to the selected day. It keeps titles, descriptions, locations, event types and participant names private. You can also open availability from **Contacts**.

For a meeting, choose **Online** or enter a room name, then add participants. Each overlapping commitment adds a conflict warning to the affected participant. You can still send the invitation. Each guest gets a meeting card in their direct chat with the organizer. Open the card or **Calendar → Invitations** to see details and accept, ignore or reject. Accepting puts the meeting on your calendar. Ignoring privately clears the pending count and lets you respond later. Rejecting removes the invitation from the calendar. Organizers can cancel a meeting from its details. The chat card then shows the cancellation.

Reminders appear inside Relay while it is open. Choose how far in advance to be alerted when you create an event. Shared public holidays come from `RELAY_HOLIDAYS`. The calendar also supports personal holiday entries.

## Group mentions, muting and read counts

Type `@` or tap the **@** button in a group chat to search by display name or username. Choose **@all** to mention everyone else, or use **Select multiple** to pick several members together. You can also type several usernames in one message. When you're the only member, there are no suggestions.

Relay highlights mentions in the conversation and adds `@` to the group's unread count for recipients. Forwarded text doesn't send a new mention. If a member's username is `all`, the picker inserts `@{all}` to address that person individually.

Select the bell in the group header to **Mute group** or **Unmute group** for your account. A muted group keeps its unread count and hides message previews unless the latest message mentions you or `@all`. Open the group to read the full conversation.

Each group message shows how many recipients have read it and how many haven't. **All read** appears when no recipients remain unread. Counts include current members who could see the message when it was sent, excluding the sender. Leaving and rejoining starts a new membership period.

## Profile status

Open **Account settings → Profile**. Type text, emoji or both in **Status**, or choose a suggestion. Select **Save status** to show it beside your name to contacts and fellow group members. Choose **Clear status** to remove it. Statuses fit on a single line and allow up to 60 Unicode code points.

## Emoji and reactions

Select **Insert emoji** in the composer to add emoji at the cursor. To make a colored word badge, choose **Custom → Create emoji**, enter up to 16 characters using letters, numbers and spaces, choose a background color and select **Save emoji**. Saved badges belong to your account. Choose a badge and press **Send** to post it as a standalone message.

Use the **+** beside a custom reaction under a message to save it to **Custom** without changing the reaction count. The same button appears beside received badges and in **Who reacted**. A checkmark shows which badges you've saved. Relay keeps the original text and color and saves each combination only once.

Open **Custom** in either emoji picker. Hover over a badge in the grid or focus it with the keyboard to reveal the trash icon. On touchscreens the icon is always visible. Select it to remove the badge from your library, or select **Undo** to restore the last removal. Sent messages, reactions and other people's libraries stay unchanged.

In a direct or group chat, select **Add reaction** beside a message to choose an emoji or badge. You can also click an existing reaction to add yours, including a badge someone else created. Each count represents distinct people. Select **Who reacted** to see their names and usernames. Click the same reaction again to remove only yours. The reaction disappears when its count reaches zero.

## Group access

Open conversation details to see the group profile and member grid. Select **View all** to expand the grid. The owner can change the photo, edit the profile and visibility, and select members to manage their roles. A group holds up to 100 members including the owner and up to three admins.

All members can use **Share group** to copy a link or send a card to a contact. Signed-in users with the link can join public groups directly. Private groups are the default. The owner or an admin can accept or reject private join requests from **Requests** or group details. The owner's **Invite** button sends a separate, preapproved invitation that expires in seven days.

The owner can reset the group link under **Edit group** to invalidate previous links and cards. Links use the current Relay address, so recipients need access to that server. A loopback address works only on the same device.

## Run the full stack locally

Use Docker with Docker Compose v2. The Dockerfiles provide the Java, Node.js and Elixir build toolchains.

From PowerShell in the repository root:

```powershell
.\start.ps1
```

The script creates `.env` with independent random database, content and broker secrets, then runs `docker compose --profile app up -d --build --wait`. It adds a missing broker password on upgrade and requires the existing database and content keys. Back up this file securely. Replacing the content key makes existing encrypted content unreadable.

For another shell, set `RELAY_DB_PASSWORD`, `RELAY_CONTENT_KEY` and `RELAY_RABBITMQ_PASSWORD` in the root `.env` with independent random values. Use at least 32 characters for the content key. Start the stack with the following command.

```sh
docker compose --profile app up -d --build --wait
```

Open [Relay](http://127.0.0.1:4310) and the [local email inbox](http://127.0.0.1:4314). Local ports are bound to loopback. Use fictional details; Mailpit captures email locally rather than delivering it to real inboxes.

### Create accounts and try a conversation

1. Choose **Join with invite** and register with `alex@relay.test`. Request a verification code and read it in Mailpit. Choose a username, display name and password, and confirm that you are at least 18. New passwords must be 8–128 characters long, include a lowercase letter, an uppercase letter, a number and a symbol, and pass the common-password checks. Spaces count toward length but not as symbols.
2. Sign in. In a separate browser profile or private window, register and sign in with `maya@relay.test`. Tabs in the same browser profile share the session cookie.
3. From Alex's account, choose **Create → Add contact**, enter Maya's exact username, and send a connection request. Accept it from Maya's **Requests** panel, then send messages or start a call.

Accounts and connections are created through these flows; there are no pre-seeded profiles or conversations. The default invitation list also includes `iris@relay.test` and `noah@relay.test`. Registering with `owner@relay.test`, the default reviewer email, creates a reviewer account that can issue invitations and handle cases concerning other users.

Stop the stack with `docker compose --profile app down`. PostgreSQL data remains in the Compose `relay-db` named volume. Adding `--volumes` removes that data.

## Develop on the host

Use JDK 21, Maven 3.9+, Node.js 22.15+ and Docker Compose. Prepare the root `.env` described above. For a new checkout, this Node.js command creates the file and refuses to overwrite an existing one:

```sh
node -e "const { randomBytes } = require('node:crypto'); require('node:fs').writeFileSync('.env', ['RELAY_DB_PASSWORD', 'RELAY_CONTENT_KEY', 'RELAY_RABBITMQ_PASSWORD'].map(key => key + '=' + randomBytes(32).toString('hex')).join('\n') + '\n', { flag: 'wx' })"
```

If the full Docker stack is running, stop its API and web containers first with `docker compose --profile app stop api web` to free their ports. Start the dependencies from the repository root:

```sh
docker compose up -d --build --wait
mvn -f api/pom.xml package
java -jar api/target/relay-api-0.1.0-SNAPSHOT.jar
```

In another terminal:

```sh
cd web
npm ci
npm run dev
```

Open [Relay](http://127.0.0.1:4310). Vite proxies `/api` to port 4311 and `/events/` to port 4312. The API imports `.env` from its working directory or its parent. Stop foreground processes with Ctrl+C and the dependencies with `docker compose down`.

### Configuration

Defaults are in [`application.properties`](api/src/main/resources/application.properties), [`vite.config.ts`](web/vite.config.ts) and [`compose.yaml`](compose.yaml).

| Setting | Purpose / default |
| --- | --- |
| `RELAY_DB_PASSWORD` | Local PostgreSQL password; required by Compose. |
| `RELAY_RABBITMQ_PASSWORD` | Local broker administrator password. RabbitMQ uses loopback ports 4316 for publishing and 4317 for management. |
| `RELAY_RABBITMQ_ENABLED` | Defaults to `true`. Set to `false` for HTTP-only processing. |
| `RELAY_CONTENT_KEY` | Persistent content encryption secret; required by the API, at least 32 characters. |
| `SPRING_DATASOURCE_URL` | Host default: `jdbc:postgresql://127.0.0.1:4313/relay`. H2 is used by isolated tests. |
| `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | Database credentials; default username `relay`, password from `RELAY_DB_PASSWORD`. |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` | Host defaults: `127.0.0.1`, `4315`. |
| `RELAY_EVENTS` | API's event service URL; host default `http://127.0.0.1:4312`. |
| `RELAY_FROM`, `RELAY_SUPPORT`, `RELAY_REVIEWER` | Defaults: `noreply@relay.test`, `support@relay.test`, `owner@relay.test`. |
| `RELAY_INVITES` | Comma-separated invited emails; defaults to Alex, Maya, Iris and Noah at `relay.test`. The reviewer email is also eligible to register. |
| `RELAY_HOLIDAYS` | Comma-separated `YYYY-MM-DD` dates shown as shared, all-day public holidays. The same dates are excluded from support deadlines, which use weekdays, 09:00–18:00 in `Asia/Kuala_Lumpur`. |
| `RELAY_SECURE` | Secure session cookies; `false` locally, `true` in hosted Compose. Sessions expire after 30 days of inactivity; up to five devices per account. |
| `RELAY_API` | Vite's API proxy target; default `http://127.0.0.1:4311`. |
| `VITE_DEVFLOW_ORIGIN` | Allowed origin for shared DevFlow issue links; default `https://localhost:5174`. Set when starting Vite or building the web client. Issue cards use only user-shared text. |

The local Compose API service explicitly sets its database, mail and event endpoints. Its other settings use application defaults; to override them in that container, add them to the service's `environment` configuration.

## Verify

Build the API and run its Spring Boot/MockMvc tests against an in-memory H2 database:

```sh
mvn -f api/pom.xml package
```

Run the Java SDK tests against the packaged API and the outbox tests against H2.

```sh
mvn -f sdk/java/pom.xml -Drelay.api.jar=../../api/target/relay-api-0.1.0-SNAPSHOT.jar verify
```

In `web/`, install dependencies and check TypeScript and the production asset build:

```sh
npm ci
npm run build
```

### Browser tests

Playwright starts an isolated API on port 4321 and Vite on port 4320. It requires the built API jar, Java on `PATH`, installed Google Chrome by default, the event service on port 4312, and a separate Mailpit instance with its HTTP API on port 4324 and SMTP on port 4325.

From the repository root, start the dependencies:

```sh
docker compose up -d --build realtime
docker run --detach --rm --name relay-test-mailbox --publish 127.0.0.1:4324:8025 --publish 127.0.0.1:4325:1025 axllent/mailpit:v1.27
```

Then run `npm test` in `web/`. The default test database is in-memory H2 and the content key is generated for the test run, leaving local conversations untouched. `RELAY_BROWSER` selects another installed Playwright browser channel. Setting `RELAY_TEST_POSTGRES=yes` switches to `jdbc:postgresql://127.0.0.1:4323/relay_test`; provision a disposable database there and set `SPRING_DATASOURCE_PASSWORD` to its password. The default database username is `relay`.

Tests cover account verification and recovery, contact consent, group membership periods, message actions and uploads, calls, moderation, and responsive navigation. See [`web/playwright.config.ts`](web/playwright.config.ts) and [CI configuration](.github/workflows/checks.yml); CI runs browser tests against PostgreSQL. Stop the test mailbox with `docker stop relay-test-mailbox` when finished.

## Hosted configuration and retention

[`compose.hosted.yaml`](compose.hosted.yaml) is a separate stack with Caddy TLS on ports 80/443, internal application services, PostgreSQL, and a backup maintenance service. It uses real SMTP instead of Mailpit.

Populate the root `.env` with the following settings before running `docker compose -f compose.hosted.yaml up -d --build`:

| Required settings | Purpose |
| --- | --- |
| `RELAY_SITE` | TLS hostname, such as `relay.example.com`; DNS must resolve to the host. |
| `RELAY_DB_PASSWORD`, `RELAY_APP_PASSWORD` | Separate PostgreSQL administrator and application-role passwords. |
| `SPRING_RABBITMQ_HOST`, `SPRING_RABBITMQ_USERNAME`, `SPRING_RABBITMQ_PASSWORD`, `RELAY_RABBITMQ_MANAGEMENT_URL` | External AMQPS broker and private HTTPS management endpoint for [automatic provisioning](rabbitmq.md#hosted-configuration). |
| `RELAY_CONTENT_KEY`, `RELAY_BACKUP_KEY` | Persistent application content key and pgBackRest repository encryption passphrase. |
| `RELAY_FROM`, `RELAY_REVIEWER`, `RELAY_SUPPORT` | Sender, initial reviewer and support email addresses. |
| `RELAY_HOLIDAYS` | Service holiday calendar; hosted Compose requires a nonempty value. |
| `SMTP_HOST`, `SMTP_USER`, `SMTP_PASSWORD` | SMTP service credentials; STARTTLS and server identity checks are enabled. |

`SMTP_PORT` defaults to 587. `RELAY_INVITES` is optional and defaults to empty in the hosted stack; the reviewer can still register and issue invitations.

The backup service takes daily full backups, archives PostgreSQL WAL, retains full backups for 30 days and performs an isolated restore rehearsal monthly. Backups reside in the local `backups` named volume; an off-host copy is a separate operational responsibility. Preserve the content and backup keys with recoverable copies of the data.

Scheduled API cleanup expires verification codes, sessions and invitations, removes authentication audit records after 90 days and other audit records and closed support cases after 180 days. Closed group archives expire after 30 days. Account deletion has a 30-day restoration window; final removal replaces the identity with a deleted-user tombstone in retained conversation history, allowing the original username to be reused without inheriting that history.
