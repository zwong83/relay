# Relay notifications

Open **Account settings → Notification studio** with a reviewer account and create an application by name. Relay assigns a permanent ID such as `hr-system-0000sg`. Applications with the same name get distinct IDs. Choose how to publish under **Access**.

- For [asynchronous RabbitMQ publishing](rabbitmq.md), save the one-time publisher password. Relay provisions the exchange, binding and permissions automatically. When **Access** shows **Ready**, use the displayed connection details from any AMQP client. For older applications select **Set up RabbitMQ** once.
- For synchronous HTTP, issue a token. Copy it to the publishing server's secret store. Relay stores its hash and never returns the token again. Rotate it to replace it immediately or revoke it to stop HTTP access. Broker permissions are managed independently.

Choose **Standard card**, fill in the channel profile, and select **Save channel**. In **API JSON**, use **Copy JSON** for a sample request with your channel ID, or create the channel through `POST /api/v1/channels` and use the returned `id`. Each recipient gets a read-only conversation when the first message arrives. The channel profile is shared across deliveries.

## Maintain an application together

In **Account settings → Notification studio**, select an application. A reviewer can open **Maintainers**, enter a Relay username and select **Add maintainer**. The person gains access immediately through their own account. Use **Remove** beside a name to revoke their access.

| Role | Permissions |
| --- | --- |
| Reviewer | Manage all applications, maintainers and API tokens |
| Maintainer | View the team and edit channels and templates for assigned applications |

Maintainers can receive messages like any other user. Adding or removing a maintainer changes who can edit the application. It has no effect on message delivery.

If someone else saves a change to the same channel while you are editing, the studio keeps your draft and rejects the outdated save. Copy any edits you want to keep, select **Reload latest changes**, then reapply them to the new version.

## Send a message

For Java 17 and later, use [`relay-java`](sdk/java/README.md). With HTTP, `relay.notifications().send(message)` returns delivery results. With [RabbitMQ](sdk/java/README.md#publish-through-rabbitmq), it waits for broker confirmation and Relay processes the message asynchronously. Both transports support `relay.outbox().enqueue(message)` through the [optional outbox](sdk/java/README.md#optional-outbox).

Use your deployment URL with HTTPS outside local development. The following example uses Bash with `RELAY_TOKEN` set in the environment. Substitute an existing channel ID and an active Relay username.

Set `recipientId` to one exact username without the `@` prefix. Each message goes only to that person. Unknown, suspended, pending-deletion and deleted accounts cannot receive new messages. Receiving a message gives no access to Notification studio.

**Previously issued tokens can now send to any active Relay user.** Relay ignores old recipient lists. Check that your publishing server chooses the intended username for every message.

```bash
curl --fail-with-body http://127.0.0.1:4310/api/v1/notifications \
  -H "Authorization: Bearer $RELAY_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{
    "channelId": "n-CHANNEL-UUID",
    "recipientId": "alex",
    "eventId": "build-42-alex",
    "title": "Build 42 passed"
  }'
```

## Send to several users

For the same card or template, send one `POST /api/v1/notifications` request with `recipientIds` instead of `recipientId`. Use 1–100 entries and one unique `eventId` for the whole request. Each active user gets a separate private conversation.

```json
{
  "channelId": "n-CHANNEL-UUID",
  "recipientIds": ["alex", "unknown.user", "maya", "alex"],
  "eventId": "build-42-team",
  "title": "Build 42 passed"
}
```

If Alex and Maya are active and the second username is unknown, the API returns HTTP 200 with two receipts. Check both arrays, even when the request succeeds.

```json
{
  "delivered": [
    { "recipientId": "alex", "id": 42, "sent": 1798545600000 },
    { "recipientId": "maya", "id": 43, "sent": 1798545600000 }
  ],
  "skipped": [
    { "index": 1, "reason": "unavailable" },
    { "index": 3, "reason": "duplicate" }
  ]
}
```

The zero-based `index` identifies the original input. Relay skips malformed values (`invalid`), unknown or inactive accounts (`unavailable`) and repeated usernames (`duplicate`). The audit trail records `notification-recipient-skipped` with the application, event ID, index, reason and username when well formed. Relay omits malformed values, notification content and tokens from these entries.

An all-skipped batch returns an empty `delivered` array. An invalid single `recipientId` still returns HTTP 409 and records a skip. Invalid credentials, channel ownership, card content, conflicting event IDs or an invalid batch structure reject the entire request.

## Standard card

A standard card requires `channelId`, `eventId`, `title` and either `recipientId` or `recipientIds`. Relay formats the card, separates the details with a divider and adds the delivery time. The inbox preview shows the title followed by the first field value when present. For example, this request displays **New issue assigned · DEV-1024**.

```json
{
  "channelId": "n-CHANNEL-UUID",
  "recipientId": "alex",
  "eventId": "DEV-1024-assigned-alex-001",
  "title": "New issue assigned",
  "description": "Fix the email verification issue",
  "fields": [
    {"label": "Issue", "value": "DEV-1024"},
    {"label": "Assigned by", "value": "Alex Wong"},
    {"label": "Priority", "value": "High"}
  ],
  "status": {"text": "In progress", "variant": "warning"},
  "progress": 65,
  "footer": "Engineering · Sprint 12"
}
```

| Field | Accepted value |
| --- | --- |
| `title` | Required nonblank text, up to 160 characters |
| `description` | Plain text up to 2,000 characters |
| `fields` | Up to 12 ordered objects with nonblank text `label` (80 characters) and `value` (300 characters) |
| `status` | Object with nonblank `text` (80 characters) and optional `variant` of `info` (default), `success`, `warning` or `danger` |
| `progress` | Integer percentage from 0 to 100 |
| `image` | Base64 PNG or JPEG data URI, or an object with `src` containing that URI and optional `alt` (160 characters). Maximum 64,000 URI characters and 1600 × 1600 pixels. |
| `footer` | Plain text up to 300 characters |

Omit unused properties. Text is literal, including braces and markup. Relay stores the resolved card encrypted, up to 96,000 serialized characters. Standard cards cannot include `templateId`, `components`, `rows`, `rowGap` or `data`. Existing template and inline layout requests continue to work on the same endpoint.

## API v1

Each request uses `Authorization: Bearer <application-token>`. Send JSON with a known Content-Length of at most 256,000 bytes. The API accepts up to 300 v1 requests per minute per source address seen by the API, which can be a shared proxy. Studio access uses the signed-in user's reviewer role or application membership. Only reviewers can change maintainer access or manage tokens.

| Method and path under `/api/v1` | JSON input | Success |
| --- | --- | --- |
| POST `/channels` | Required `name` (1–64 characters), optional `description` (300) and `avatar` (image data URI). Both default to empty. | `{"id":"n-…"}` |
| PATCH `/channels/{id}` | Any profile fields. Omit to keep, use an empty string to clear description or avatar. | Channel ID as above |
| POST `/templates` | `channelId`, `name` (1–64 characters) and a layout | `{"id":"…"}` |
| PATCH `/templates/{id}` | Same fields as creation. Replace the name and entire layout within the original channel. | Template ID as above |
| POST `/templates/preview` | `channelId` and standard card fields, or a custom layout or template | Resolved card or layout without sending it. |
| POST `/notifications` | Preview fields, `eventId` (nonblank, up to 128 characters) and either `recipientId` or `recipientIds` | Single receipt `{"id":42,"sent":1798545600000}` or batch `delivered` and `skipped` arrays. Times use Unix milliseconds. |
| GET `/notifications/{id}` | No body | `id`, `sent`, `channelId`, `recipientId`, `eventId` for a stored delivery |

A successful send confirms storage. It does not indicate that the user opened the message. For retries, repeat the same JSON object including key order. While any deliveries for that event exist, Relay returns their original receipts and rejects changed content or recipients. To send to corrected usernames, use a new event ID and include only those users. A request with zero deliveries reserves no event ID. Final account removal deletes that recipient's deliveries. Editing a channel updates its displayed identity for existing conversations.

## Existing custom layouts

To keep using a saved template, send `templateId` and `data` alongside the channel, recipient and event IDs. Select the saved template in the studio's **Format** menu to view its example. For inline layouts, omit `templateId`.

Supply either `components` (one full row each) or `rows` (1–24), with optional `rowGap` in pixels (default 6). A row accepts `gap` between columns (default 8) and `columns` with spans of `[12]`, `[6,6]`, `[4,8]`, `[8,4]` or `[4,4,4]`. An empty column can omit its component. Narrow cards stack columns. Gap and vertical padding are integers from 0 to 24. Each component supports `width` (30–100 percent, default 100), `align` (left by default, center or right) and `padding` (default 4).

```json
{
  "name": "Build status",
  "channelId": "n-CHANNEL-UUID",
  "rowGap": 8,
  "rows": [{
    "gap": 12,
    "columns": [
      {"span": 8, "component": {"type": "heading", "text": "{{title}}"}},
      {"span": 4, "component": {"type": "badge", "text": "{{status}}", "align": "right"}}
    ]
  }]
}
```

| Component type | Content |
| --- | --- |
| `heading`, `text`, `date`, `footer` | Required plain `text` up to 2,000 characters. Format dates in the application. |
| `field` | `label` (80) and `text` (2,000) |
| `fields` | 1–12 `items` containing `label` (80) and `value` (300) |
| `badge` | `text` and optional `variant` of info (default), success, warning or danger |
| `progress` | Integer `value` from 0 to 100 or a variable containing the percentage |
| `list` | 1–12 text strings in `items`, each up to 300 characters |
| `image` | `src` and alternate `text` (160). Images and profile pictures use base64 PNG or JPEG data URIs up to 64,000 characters and 1600 × 1600 pixels. |
| `divider`, `spacer` | No content fields |

Insert `{{key}}` in text, field labels and values, list items or the entire progress value. Keys start with an ASCII letter and use letters, digits, underscores and dots up to 64 characters. Supply a flat `data` object with string, numeric or boolean values. Values are substituted once. Omit unused fields. Unknown properties are ignored during rendering, while unknown component types fail validation. At least one content component is required. The serialized components together must fit 96,000 characters. The first content component supplies the inbox preview.

## Errors and operations

HTTP 400 indicates malformed input, 401 an invalid or revoked token, 403 a rejected browser origin, 409 a validation, permission or event conflict (see `error` in the JSON response), 411 missing request length, 413 an oversized request and 429 rate limiting. On 429 wait for the next minute. Correct other 4xx responses before retrying. Limit each application to 20 channels and 100 templates.

### Integration decisions

1. External servers choose one or more Relay usernames per request. Reviewers control credentials and assign maintainers.
2. Synchronous JSON over HTTP gives publishers a durable receipt without a broker. Relay's existing live updates refresh the inbox after commit.
3. One application owns multiple channels and templates. Publishing creates a recipient thread on first delivery. Revoking the token stops new deliveries and preserves history.
4. The v1 contract uses UTF-8 JSON, bearer authentication and no-store responses. Successful calls return 200. Validation follows Relay's 409 error envelope. Invalid credentials return 401. Requests exceeding the size or rate limit return 413 or 429.
5. Application writes serialize on the application row. Deliveries are immutable and deduplicated by application and event ID. Retry an identical delivery after a timeout with bounded backoff. Avoid retrying creation of channels or templates automatically. Inbox pages contain 50 newest messages before an exclusive ID.
6. Extend v1 with optional fields. Coordinate migration to a new version before removing or changing required fields.
7. Use Relay's audit trail for application management and delivery identifiers. Monitor HTTP errors and response times without logging tokens or message bodies.
8. Verification targets include ownership, revoked credentials, invalid content, safe retries, snapshots, recipient isolation, read-only controls and standard cards alongside existing layouts. Check the API suite and browser journey before rollout.
