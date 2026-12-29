# Relay notifications

Open **Account settings → Notification studio** with a reviewer account. Create an application, approve the recipient usernames, and issue a token under **Access**. Copy the token to the publishing server's secret store. Relay stores its hash and never returns the token again. Rotate it to replace it immediately or revoke it to stop API access.

Choose **Standard card**, fill in the channel profile, and select **Save channel**. In **API JSON**, use **Copy JSON** for a sample request with your channel ID, or create the channel through `POST /api/v1/channels` and use the returned `id`. Each recipient gets a read-only conversation when the first message arrives. The channel profile is shared across deliveries.

## Maintain an application together

In **Account settings → Notification studio**, select an application. A reviewer can open **Maintainers**, enter a Relay username and select **Add maintainer**. The person gains access immediately through their own account. Use **Remove** beside a name to revoke their access.

| Role | Permissions |
| --- | --- |
| Reviewer | Manage all applications, maintainers, recipients and API tokens |
| Maintainer | Manage recipients, view the team and edit channels and templates for assigned applications |
| Recipient | Read notifications, mute and pin conversations |

Maintainer and recipient access are independent. Adding someone as a maintainer does not subscribe them to messages. Only reviewers can manage the team or issue tokens.

### Manage recipients

Reviewers and assigned maintainers can open **Recipients** in Notification studio. Enter one or more existing Relay usernames separated by commas, then select **Add recipient** or **Add recipients**. Select **Remove** beside a username to stop future deliveries to that person across the application. Existing messages and maintainer access are preserved.

Each edit affects only the usernames you specify. The studio refreshes the list after each successful edit. Select **Reload latest changes** to see teammates' edits at any time.

Repeated adds or removals leave the list unchanged. If two editors add and remove the same person, the last operation the server applies determines whether that person receives future messages.

There is no fixed limit on the total number of recipients. Add up to 100 usernames at a time, including when creating an application. If a batch includes an unknown username or exceeds 100 entries, Relay rejects the entire batch.

**Search recipients** matches any part of a username or display name, regardless of case. You can include the `@` prefix. Results are sorted by username and shown 50 per page. Use **Previous** and **Next** to browse. Clear the search to return to the full list.

If someone else saves a change to the same channel while you are editing, the studio keeps your draft and rejects the outdated save. Copy any edits you want to keep, select **Reload latest changes**, then reapply them to the new version.

## Send a message

Use your deployment URL with HTTPS outside local development. The following example uses Bash with `RELAY_TOKEN` set in the environment. Substitute an existing channel ID and approved username.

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

## Standard card

Only `channelId`, `recipientId`, `eventId` and `title` are required. Relay formats the card, separates the details with a divider and adds the delivery time. The inbox preview shows the title followed by the first field value when present. For example, this request displays **New issue assigned · DEV-1024**.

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

Each request uses `Authorization: Bearer <application-token>`. Send JSON with a known Content-Length of at most 256,000 bytes. The API accepts up to 300 v1 requests per minute per source address seen by the API, which can be a shared proxy. Studio access uses the signed-in user's reviewer role or application membership. An application token cannot change its audience.

| Method and path under `/api/v1` | JSON input | Success |
| --- | --- | --- |
| POST `/channels` | Required `name` (1–64 characters), optional `description` (300) and `avatar` (image data URI). Both default to empty. | `{"id":"n-…"}` |
| PATCH `/channels/{id}` | Any profile fields. Omit to keep, use an empty string to clear description or avatar. | Channel ID as above |
| POST `/templates` | `channelId`, `name` (1–64 characters) and a layout | `{"id":"…"}` |
| PATCH `/templates/{id}` | Same fields as creation. Replace the name and entire layout within the original channel. | Template ID as above |
| POST `/templates/preview` | `channelId` and standard card fields, or a custom layout or template | Resolved card or layout without sending it. |
| POST `/notifications` | Preview fields plus `recipientId` (exact Relay handle) and `eventId` (nonblank string up to 128 characters) | `{"id":42,"sent":1798545600000}` with Unix milliseconds |
| GET `/notifications/{id}` | No body | `id`, `sent`, `channelId`, `recipientId`, `eventId` for a stored delivery |

A successful send confirms storage. It does not indicate that the user opened the message. Use a distinct event ID per recipient. For retries, repeat the same JSON object including key order. Relay returns the original receipt while the message exists and rejects different content with the same event ID. Final account removal deletes that recipient's deliveries and grants. Editing a channel updates its displayed identity for existing conversations.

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

HTTP 400 indicates malformed input, 401 an invalid or revoked token, 403 a rejected browser origin, 409 a validation, permission or event conflict (see `error` in the JSON response), 411 missing request length, 413 an oversized request and 429 rate limiting. On 429 wait for the next minute. Correct other 4xx responses before retrying. Limit each application to 100 approved recipients, 20 channels and 100 templates.

### Integration decisions

1. External servers publish private messages to approved Relay handles. Reviewers control credentials and share recipient management with assigned maintainers. This targets transactional alerts within Relay's existing deployment and polling latency.
2. Synchronous JSON over HTTP gives publishers a durable receipt without a broker. Relay's existing live updates refresh the inbox after commit.
3. A reviewer creates an application, assigns handles and issues or revokes its token in Notification studio. One application owns multiple channels and templates. Publishing creates a recipient thread on first delivery. Removing access prevents new deliveries and preserves history.
4. The v1 contract uses UTF-8 JSON, bearer authentication and no-store responses. Successful calls return 200. Validation follows Relay's 409 error envelope. Invalid credentials return 401. Requests exceeding the size or rate limit return 413 or 429.
5. Application writes serialize on the application row. Deliveries are immutable and deduplicated by application and event ID. Retry an identical delivery after a timeout with bounded backoff. Avoid retrying creation of channels or templates automatically. Inbox pages contain 50 newest messages before an exclusive ID.
6. Extend v1 with optional fields. Coordinate migration to a new version before removing or changing required fields.
7. Use Relay's audit trail for application management and delivery identifiers. Monitor HTTP errors and response times without logging tokens or message bodies.
8. Verification targets include ownership, revoked credentials, invalid content, safe retries, snapshots, recipient isolation, read-only controls and standard cards alongside existing layouts. Check the API suite and browser journey before rollout.
