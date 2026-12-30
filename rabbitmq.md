# Publish Relay notifications through RabbitMQ

External applications can publish directly over AMQP 0-9-1. Any compatible client works. Relay consumes messages in the API process and uses the same transactional delivery service as [POST /api/v1/notifications](notifications.md). Use HTTP when the caller needs a synchronous receipt or the list of skipped users.

## Create a publisher

RabbitMQ is enabled by default. Run [Relay locally](README.md#run-the-full-stack-locally) with the normal Compose stack. The PowerShell launcher generates a broker administrator password on first use, including for an existing local installation. The broker listens on `127.0.0.1:4316` and its management endpoint on `127.0.0.1:4317`.

1. As a reviewer, open **Account settings → Notification studio**. Enter an application name such as **Release Monitor**. Relay generates a permanent ID such as `release-monitor-000001`.
2. Select **Create application**. Under **Access**, copy the one-time RabbitMQ password to the external application's secret store. Wait for **Ready**. Relay creates the exchange, binds it to the inbox and grants a dedicated user write access to that exchange only. Each application is configured automatically, with no per-application server settings or restarts.
3. Under **Profile**, save a channel. Use **API JSON** to copy the payload and replace the recipient with an active username. Read the connection details under **Access**. The application ID selects the exchange and the channel ID selects the conversation.
4. If you lose the password, choose **Rotate RabbitMQ password**. The broker disconnects old publisher sessions during rotation. Update the external application with the new password. HTTP tokens are independent.

The suffix encodes a shared database sequence in lowercase Base36, padded to at least six characters. For example, 1024 becomes `0000sg`. The prefix is shortened as needed to fit the 36-character limit. A name with no usable ASCII characters gets the prefix `app`. Duplicate names are allowed and sequence gaps are normal. Use the ID shown in **Access**.

Existing IDs and publisher credentials remain valid. For an application without a publisher, select **Set up RabbitMQ** under **Access**. Relay reuses the application ID where possible and assigns a readable publisher ID to older UUID-based applications. HTTP tokens, channel links and delivery history stay intact.

## Send from an external application

Java applications can use [`relay-java` with RabbitMQ](sdk/java/README.md#publish-through-rabbitmq) to handle connections, confirms, returns and optional JDBC retries. Applications using their own AMQP client can publish the same payload directly.

| AMQP setting | Value |
| --- | --- |
| Exchange | `relay.notifications.v1.<application ID>` |
| Routing key | `publish` |
| Properties | `content_type=application/json`, `delivery_mode=2` (persistent) |
| Reliability | Enable publisher confirms and `mandatory`. Handle returns, negative confirms and timeouts. |
| Body | One UTF-8 JSON object up to 256,000 bytes, with no Relay token, `appId` or wrapper |

The [Python example](examples/rabbitmq/publish.py) reads JSON from standard input. Install [aio-pika](https://docs.aio-pika.com/apidoc.html) in a virtual environment and set `RELAY_APP_ID` and `RELAY_AMQP_URL` through your secret manager or shell. For `RELAY_APP_ID=release-monitor-000001`, the local URL has the form `amqp://relay-pub-release-monitor-000001:URL_ENCODED_PASSWORD@127.0.0.1:4316/relay`. Use an actual channel ID and active usernames.

```sh
python -m pip install "aio-pika>=9.5,<10"
python examples/rabbitmq/publish.py <<'JSON'
{
  "channelId": "REPLACE_WITH_CHANNEL_ID",
  "eventId": "release-42-ready",
  "recipientIds": ["alex", "zwong"],
  "title": "Release 42 is ready",
  "description": "The deployment completed successfully."
}
JSON
```

A [publisher confirm](https://www.rabbitmq.com/docs/4.2/confirms) reports broker acceptance. A mandatory return means the message was unroutable, even when confirmed. Check the exchange, key and binding before resending. To handle network errors or uncertain outcomes, persist the original bytes and retry with bounded backoff and the same event ID. Use a producer outbox if sending must survive a crash between a business transaction and publishing. Relay cannot retry a message that never reached RabbitMQ.

## Hosted configuration

Use a dedicated RabbitMQ 4.2 broker with the [management plugin](https://www.rabbitmq.com/docs/4.2/http-api-reference) enabled. The hosted Compose stack connects to an external broker. Configure these environment variables once per deployment. Use certificates trusted by the JVM and `amqps://` for publishers.

| Variable | Value |
| --- | --- |
| `RELAY_RABBITMQ_ENABLED` | Defaults to `true`. Set to `false` on all API replicas for HTTP only. |
| `SPRING_RABBITMQ_HOST`, `SPRING_RABBITMQ_PORT` | Broker hostname and AMQPS port (hosted default 5671). |
| `SPRING_RABBITMQ_VIRTUAL_HOST` | Dedicated virtual host, default `relay`. |
| `SPRING_RABBITMQ_USERNAME`, `SPRING_RABBITMQ_PASSWORD` | Relay service credentials for queue and exchange declaration, binding and inbox consumption. |
| `RELAY_RABBITMQ_MANAGEMENT_URL` | Private management base URL such as `https://broker.internal:15671` without the `/api` suffix. |
| `RELAY_RABBITMQ_ADMIN_USER`, `RELAY_RABBITMQ_ADMIN_PASSWORD` | Private management credentials authorized to provision users, set permissions and disconnect sessions. Defaults to the service credentials. |
| `SPRING_RABBITMQ_SSL_ENABLED`, `SPRING_RABBITMQ_SSL_VERIFY_HOSTNAME` | Use `true` for TLS outside Compose. Hosted Compose sets both. |

**Broker administrators** must reserve the global `relay-pub-` username prefix and the `relay.notifications.v1` topology for this installation. RabbitMQ users are shared across virtual hosts. The provisioner updates accounts under that prefix. Keep the management endpoint private, protect administrator credentials, and never share them with publishers. The [publisher permissions](https://www.rabbitmq.com/docs/4.2/access-control) grant no configuration, read, default exchange, or management access. Relay verifies the broker-supplied exchange against the database, then checks channel ownership. To suspend a publisher, clear its broker permissions and close its connections. Complete or pause any pending rotation first.

**Recovery.** Application creation commits a durable setup job alongside the application. The worker locks one pending publisher at a time, retries failed setup every 30 seconds and clears the encrypted password from the database on success. HTTP stays available while AMQP is offline. If setup stays pending, inspect `notification_publisher_pending` logs, check broker connectivity and administrator access, and wait for `notification_publisher_configured`. Preserve the broker volume and back up its definitions. If the broker is rebuilt empty, rotate each publisher password to recreate the account and binding. Removing the consumer leaves any queued messages on the broker.

## Delivery and operations

1. **Command.** Each publish requests one notification for `recipientId` or up to 100 entries in `recipientIds`. Split larger batches across unique event IDs. Valid recipients receive the card even when others are skipped. Relay audits skips. An unavailable single recipient also causes rejection. An all-skipped batch completes without a receipt.
2. **Ownership.** Producers own event IDs and the [v1 body](notifications.md). Relay owns validation, storage, inbox updates and acknowledgements. Treat the broker, dead letters and backups as sensitive because they contain plaintext commands. Encrypt broker storage, restrict operator access and set a retention policy. Use a new exchange and queue version for incompatible changes.
3. **Guarantees.** Delivery is at least once. There is no global ordering guarantee. Replaying the same JSON with the same field order and event ID reuses existing deliveries across AMQP and HTTP while receipts remain stored. A changed payload conflicts. With no stored deliveries, an event ID is unreserved. The [Java outbox](sdk/java/README.md#optional-outbox) retries transient publish failures for up to 24 hours per cycle. Its `PUBLISHED` state records a routed broker confirmation. Relay may still reject the command during processing.
4. **Processing.** Each attempt uses a new transaction with a 12-second timeout. Relay acknowledges after commit. Invalid commands are rejected immediately. Other processing failures get two retries after 500 ms and 2 s while the delivery remains unacknowledged. Interruptions during backoff requeue the delivery. A disconnect can cause redelivery. Exhausted attempts and rejected commands go to `relay.notifications.v1.dead`.
5. **Topology.** Tested with RabbitMQ 4.2, Spring AMQP 3.2.7 and Java AMQP client 5.25.0 on the server. The Java SDK uses AMQP client 5.37.1. Relay declares durable direct exchanges bound to the shared durable [quorum queue](https://www.rabbitmq.com/docs/4.2/quorum-queues) `relay.notifications.v1`, with a delivery limit of five, reject-publish overflow and at-least-once dead lettering to a durable quorum queue. Both queues are non-exclusive and retained when consumers stop. Compose runs one node. Use a replicated cluster for high availability.
6. **Operations.** One consumer per API instance prefetches one command so a retry holds one delivery. Scale across replicas. Set broker message-size and queue byte limits for your traffic, use reject-publish overflow and alert on backlog age, unacknowledged counts, zero consumers, negative confirms, returns, redeliveries, disk alarms and any dead letters. Monitor `notification_retry` and `notification_rejected` warnings by application and hashed event ID. Codes 7101–7104 identify route, payload, command and exhausted processing failures respectively. Logs omit message bodies, credentials and raw event IDs.
7. **Recovery and verification.** Inspect dead letters with a restricted operator account. Verify the source application independently, correct the cause, and republish through that application's exchange with confirms and mandatory routing. Acknowledge the dead letter only after successful routing or an explicit discard decision. Never blindly replay every failure. [CI](.github/workflows/checks.yml) runs an isolated broker on port 4326 with management on 14326 and runs the broker tests with `RELAY_TEST_RABBITMQ=yes`. Tests cover automatic provisioning, credential rotation, failed setup recovery, publisher restrictions, worker disconnect, duplicates, HTTP retries, partial batches, invalid commands and replay. Multi-node failover and sustained capacity need deployment-specific tests.
