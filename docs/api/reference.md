# OurKanban API 1.6.0

> Available: every endpoint below is served at /api/v1.

Base URL: `/api/v1`. All paths below are relative to it.

## Introduction

The OurKanban API gives you programmatic, full-power access to everything you can do in the web app: working groups, projects, columns, drawers, tasks, calendar events, blackboards, members, roles, files, notifications and the activity log. Anything a person can do by clicking, a script or an AI agent can do through the API.

It is a resource-oriented JSON-over-HTTPS API with predictable URLs, standard HTTP verbs and status codes, cursor pagination, webhooks and a realtime event stream. It is designed to be equally comfortable for humans writing integrations and for LLM agents that discover and call tools on their own.

| Property | Value |
| --- | --- |
| Base URL | `https://<your-host>/api/v1` |
| Format | JSON (`application/json`), UTF-8, camelCase keys |
| Auth | API key or OAuth access token in `Authorization: Bearer ...` |
| Machine-readable spec | `GET /api/v1/openapi.json` (OpenAPI 3.1) and the Markdown / OpenAPI export on this page |
| Status | Available. All `/api/v1` endpoints are served. Create an API key in Account settings → API keys (or with `POST /api-keys`). Uploads are limited to 20 MB, or 95 MB for projects to import. |

## Quickstart

1. Create an API key in Account settings > API keys (or with `POST /api-keys`). Copy it: the secret is only shown once.

2. Call the API with the key as a bearer token:

```bash
curl https://<your-host>/api/v1/me \
  -H "Authorization: Bearer okb_live_3f9c..."
```

3. List your projects, then create a task in the first column:

```bash
curl https://<your-host>/api/v1/projects?limit=5 -H "Authorization: Bearer $OKB_KEY"

curl -X POST https://<your-host>/api/v1/projects/prj_7Hq2/tasks \
  -H "Authorization: Bearer $OKB_KEY" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 5d1c7a0e-create-login-bug" \
  -d '{"title":"Fix login bug","columnId":"col_9aB1","priority":"HIGH"}'
```

## Authentication & scopes

Every request (except endpoints marked public) needs `Authorization: Bearer <token>`. Three kinds of token are accepted:

- **Personal API keys** (`okb_live_...`, `okb_test_...`): long-lived, created by a user, limited to the scopes and projects chosen at creation. Best for scripts, CI and agents.
- **OAuth 2.1 access tokens** (authorization code + PKCE): for third-party apps acting on behalf of a user who approved a consent screen. Valid for 1 hour, refreshable. See "Connecting apps with OAuth".
- **Session JWTs**: what the web app itself uses. Accepted so the web client and the public API are the same API, but not meant for integrations.

A key never has more power than the user who owns it: the effective permission of a call is the intersection of the key scopes, the key project restrictions and the user role permissions inside the project.

| Scope | Grants |
| --- | --- |
| `profile:read` / `profile:write` | Your own user profile, preferences and avatar |
| `workgroups:read` / `workgroups:write` | Working groups, their members and invitations |
| `projects:read` / `projects:write` | Projects, settings, themes, templates, export/import, and the arrangement of your personal space |
| `members:read` / `members:write` | Project members, roles and permissions |
| `tasks:read` / `tasks:write` | Columns, drawers, tasks, labels, comments, checklists, dependencies |
| `events:read` / `events:write` | Calendar events and calendar feeds |
| `blackboard:read` / `blackboard:write` | Blackboards and their elements |
| `files:read` / `files:write` | Uploads and attachments |
| `notifications:read` / `notifications:write` | Inbox and announcements |
| `activity:read` | Activity / audit log |
| `webhooks:manage` | Webhook endpoints and deliveries |
| `keys:manage` | Create and revoke API keys (cannot be granted to a key by default) |
| `admin` | Destructive group/project administration (delete, transfer ownership) |

Shortcut scopes: `read` (all `:read`), `write` (all `:read` and `:write`). Missing scope returns `403 insufficient_scope` with the required scope in the error body.

## Connecting apps with OAuth

Third-party apps use OAuth 2.1: authorization code with PKCE (S256), public clients without a secret. Everything can be discovered from `/.well-known/oauth-authorization-server`; the MCP server also has `/.well-known/oauth-protected-resource/api/v1/mcp`, which its `401` responses point to.

| Step | Address |
| --- | --- |
| Register (RFC 7591) | `POST /api/v1/oauth/register` with `client_name` and `redirect_uris`. Not needed if your `client_id` is the https URL of a Client ID Metadata Document. |
| Ask the user | `/oauth/authorize` in the browser, with `response_type=code`, `client_id`, `redirect_uri`, `code_challenge`, `code_challenge_method=S256`, `scope`, `state` and optionally `resource` |
| Get tokens | `POST /api/v1/oauth/token`, form-encoded, `grant_type=authorization_code` or `refresh_token` |
| Disconnect (RFC 7009) | `POST /api/v1/oauth/revoke`, form-encoded, `token` and `client_id` |

- Scopes are `read` and `write`, and the user can grant `read` when the app asked for `write`. Apps never get `profile:write`, `keys:manage`, `webhooks:manage` or `admin`, so they cannot change your password, create keys, or delete groups and projects.
- Access tokens last 1 hour. Every refresh returns a new refresh token, valid for 60 days; reusing an old one ends the connection.
- A token requested with the MCP server as `resource` works only there.
- Users see and disconnect their apps in Account settings, or with `GET` and `DELETE /oauth/grants`.

## Connecting Claude

OurKanban has a connector for Claude: once it is connected, you can ask Claude about your projects, or have it create and move tasks, from any chat. You need an OurKanban account and this address:

```text
https://twinchainstudiostesting.es/api/v1/mcp
```

### Add the connector

1. In Claude on the web, open **Customize**, then **Connectors** (`https://claude.ai/customize/connectors`), and choose **Add custom connector**.
2. Paste the address above. If Claude asks how to sign in, choose OAuth or **Sign in now**, depending on what it shows. There is no client ID or secret to fill in.
3. Add it and press **Connect**. OurKanban opens: sign in, choose **Read and write** or **Read only**, and press **Connect**.
4. In a chat, press **+**, then **Connectors**, and turn it on. Try asking "What projects do I have in OurKanban?".

On Claude Team and Enterprise plans, an owner first adds the connector in **Organization settings**, then **Connectors**. After that, each member presses **Connect** and signs in with their own OurKanban account. Free Claude plans allow one custom connector. Names in Claude may change slightly over time.

### Claude Code

Run this in a terminal, then type `/mcp` inside Claude Code and choose `ourkanban` to sign in:

```bash
claude mcp add --transport http ourkanban https://twinchainstudiostesting.es/api/v1/mcp
```

### What Claude can and cannot do

- It acts as the user who signed in: it sees what you see, has your permissions in each project, and its changes are recorded in the activity log under your name.
- With **Read only** it cannot change anything. With **Read and write** it can also create, edit, move and delete things such as tasks, events and blackboards.
- It can never delete or move projects, delete or transfer groups, change your account (username, password, picture, preferences), or manage API keys, connected apps or webhooks. This is on purpose.

### Disconnect it

In OurKanban, open Account settings and press **Disconnect** next to Claude under **Connected apps**. Its access stops at once. To change between read only and read and write, disconnect it and connect it again.

## Conventions

- **IDs** are opaque, prefixed strings: `usr_`, `wg_`, `prj_`, `col_`, `tsk_`, `evt_`, `mem_`, `rol_`, `lbl_`, `cmt_`, `bb_`, `el_`, `fil_`, `whk_`, `key_`, `act_`, `job_`, `ntf_`, `thm_`. Never parse them.
- **Timestamps** are ISO 8601 in UTC (`2026-12-20T21:05:31Z`). **Dates** without time (task start/end) are `YYYY-MM-DD`.
- **PATCH** uses JSON Merge Patch semantics (RFC 7386): send only the fields you want to change; `null` clears a field.
- **PUT** replaces a whole sub-resource (e.g. the label set of a task).
- **Actions** that are not plain CRUD use a verb sub-path with POST: `POST /tasks/{taskId}/move`, `POST /projects/{projectId}/archive`.
- **Enums** are UPPER_SNAKE_CASE strings. Unknown enum values may be added in the future; clients must tolerate them.
- **Path parameters** (`{projectId}`, `{taskId}`, ...) are the IDs described above.
- Every response carries `X-Request-Id`; include it when reporting problems. It is also stored in the activity log.

## Pagination, filtering & sorting

All list endpoints are cursor-paginated and return the same envelope:

```json
{
  "data": [ { "id": "tsk_1", "...": "..." } ],
  "nextCursor": "eyJpZCI6InRza18xIn0",
  "hasMore": true,
  "totalCount": 132
}
```

- `limit` (1-200, default 50) and `cursor` page through results. `totalCount` is only computed when you pass `count=true`.
- `sort=field` or `sort=-field` (descending). Multiple: `sort=-priority,dueDate`.
- Filters are plain query parameters documented per endpoint. Repeat a parameter or use commas for OR: `priority=HIGH,CRITICAL`.
- Range filters use suffixes: `dueBefore`, `dueAfter`, `updatedSince`.
- `fields=id,title` returns a sparse object; `expand=assignee,column` inlines related objects instead of IDs. Both reduce round trips, which matters for agents with small context windows.
- `q=` performs full-text search where supported.

## Errors

Errors use RFC 9457 Problem Details (`application/problem+json`) with a stable machine-readable `code`:

```json
{
  "type": "https://<your-host>/docs/api#errors",
  "title": "Validation failed",
  "status": 422,
  "code": "validation_failed",
  "detail": "title must not be blank",
  "errors": [ { "field": "title", "code": "blank", "message": "must not be blank" } ],
  "requestId": "req_01JF3Q..."
}
```

| Status | code | When |
| --- | --- | --- |
| 400 | `bad_request` | Malformed JSON, unknown parameter, wrong type |
| 401 | `unauthenticated` | Missing, expired or revoked token |
| 403 | `forbidden` / `insufficient_scope` | Role permission or key scope missing |
| 404 | `not_found` | Object does not exist or you cannot see it |
| 409 | `conflict` | State conflict (e.g. already a member, column not empty) |
| 412 | `version_mismatch` | `If-Match` does not match the current version |
| 413 | `payload_too_large` | Upload above the size limit |
| 415 | `unsupported_media_type` | Wrong upload type |
| 422 | `validation_failed` | Semantically invalid body; see `errors[]` |
| 429 | `rate_limited` | Too many requests; see `Retry-After` |
| 500/503 | `internal_error` / `unavailable` | Our fault. Safe to retry idempotent requests. |

## Rate limits

Limits are applied per API key (or per user for session tokens). Every response includes:

- `RateLimit-Limit`: requests allowed in the window (600 per minute per API key or user).
- `RateLimit-Remaining`: requests left in the window.
- `RateLimit-Reset`: seconds until the window resets.
- On `429`, wait `Retry-After` seconds. Bulk and batch endpoints count as one request per 25 operations.

## Idempotency & concurrency

Send `Idempotency-Key: <unique string>` on any POST. If the same key is replayed within 24h with the same body, the original response is returned instead of creating a duplicate. This makes retries safe for flaky networks and for agents that may repeat a tool call.

Mutable objects carry a `version` integer, also exposed as the `ETag` header. Send `If-Match: <version>` on PATCH/DELETE to avoid overwriting someone else's change (a teammate dragging the same card in the browser, for example). A stale version returns `412 version_mismatch` with the current object in `current`.

Endpoints flagged dry-run accept `?dryRun=true`: the request is fully validated and permission-checked and returns what would happen, without persisting. Ideal for agents to preview destructive or bulk actions before asking a human to confirm.

## Versioning & deprecation

- The major version lives in the URL (`/api/v1`). Breaking changes only ship in a new major version.
- Additive changes (new fields, endpoints, enum values, event types) can ship at any time.
- Deprecated endpoints return `Deprecation` and `Sunset` headers at least 6 months before removal, and are listed in `GET /changelog`.

## Webhooks

Register an HTTPS endpoint to receive events as they happen (`POST /webhooks`). Each delivery is a POST with a JSON body shaped like an activity entry:

```json
{
  "id": "dlv_01JF...",
  "event": "task.moved",
  "createdAt": "2026-12-20T21:05:31Z",
  "projectId": "prj_7Hq2",
  "actor": { "type": "USER", "userId": "usr_12", "source": "WEB" },
  "data": { "task": { "id": "tsk_88", "columnId": "col_done" }, "from": { "columnId": "col_doing" } }
}
```

- Signature: `OurKanban-Signature: t=<unix>,v1=<hex HMAC-SHA256 of "t.body" with the webhook secret>`. Reject timestamps older than 5 minutes.
- Respond 2xx within 10 s. Failures are retried with exponential backoff for up to 24 h, then the endpoint is disabled and its owner notified.
- Deliveries are at-least-once; de-duplicate by `id`.
- Subscribe with event patterns: `task.*`, `project.updated`, `*`. Full list: `GET /webhooks/event-types`.

## Realtime

Two ways to receive live changes without polling. The SSE stream emits the same event objects as webhooks; the WebSocket channel is what the web app uses.

- **Server-Sent Events**: `GET /api/v1/stream?projects=prj_7Hq2,prj_9x&events=task.*`. Plain HTTP, works with curl and most agent runtimes. Supports `Last-Event-ID` for resuming.
- **WebSocket (STOMP)**: connect to `/ws`, send a session token in the `Authorization` connect header (API keys are not accepted; use SSE), and subscribe to `/topic/projects/{projectId}/tasks`, `/columns` or `/drawers` (the ordered list, after any change to it), `/events`, `/theme` (`{ activeThemeId }`), `/blackboards` or `/blackboards/live`.
- Your own personal space sends `/topic/users/{userId}/personal-space`: `PROJECTS` when the projects you are in change, and `LAYOUT` when you rearrange it in another tab.
- `/blackboards` carries saved changes: `ELEMENT_SAVED`, `ELEMENT_DELETED` and `BOARDS_CHANGED` (the list of blackboards). `/blackboards/live` carries what people are doing right now and is never stored: pointers, elements being dragged and text being typed. Publish yours to `/app/blackboard`.
- Blackboard events for SSE and webhooks: `blackboard.created`, `blackboard.updated`, `blackboard.deleted`, `blackboard.restored`, and `element.*` for what is on them.

## Themes

A theme is a .zip that changes how the board page of a project looks: colours, shapes, fonts, images, animations, and whole scenes with their own scripts behind or in front of the app. There is a working example to start from at `/theme-template.zip`. A single .css file also works.

| File | What it does |
| --- | --- |
| `theme.json` | Optional: `name`, `description`, `mode` (`light` or `dark` to force one), `styles` (list of .css files, in order), `background`, `overlay` and `preview` (paths). |
| `theme.css` | Applied to the page after the styles of the app. Without `styles`, every .css in the root is used. |
| `background.html` | A page behind the app, as large as the window. The app becomes transparent in front of it. |
| `overlay.html` | A transparent page in front of the app, behind menus and dialogs. Clicks go through it. |
| Anything else | Images, fonts, .js, videos, 3D models or .wasm that those files use, with relative paths. |

Limits: 10 MB (25 MB unpacked), 300 files and 1 MB of CSS per theme, and 50 themes per project.

### Styles

- **Colours** are variables with the form `hue saturation% lightness%`: `--background`, `--foreground`, `--card`, `--popover`, `--primary`, `--secondary`, `--muted`, `--accent`, `--destructive`, `--border`, `--ring`, `--event`, `--assignee`, `--priority-low`, `--priority-medium`, `--priority-high`, most of them with a `-foreground` or `-text` pair, and `--radius`. Set them in `:root`; for one mode only, in `:root:not(.dark)` or `.dark`.
- **Parts** have stable names, unlike the classes of the app. Use `[data-part="..."]`: `page`, `top-bar`, `main`, `project-header`, `project-title`, `tabs`, `filters`, `kanban`, `column`, `column-header`, `column-title`, `column-body`, `add-column`, `add-task`, `drawers`, `drawer`, `task`, `task-title`, `task-description`, `task-assignee`, `task-dates`, `calendar`, `calendar-day`, `calendar-task`, `calendar-event`, `timeline`, `timeline-bar`, `blackboard`, `blackboard-grid`, `blackboard-element`, `panel`, `dialog`, `dialog-overlay`.
- **State**: `task` has `data-priority`, `data-mine`, `data-selected` and `data-dragging`; `column` has `data-name` and, if it is for finished tasks, `data-done`; `calendar-day` has `data-today`; `blackboard-element` has `data-kind`; and `<html>` has `data-view` (`kanban`, `calendar`, `timeline`, `blackboard` or `split`).
- Do not set `transform` on `column` or `task`: dragging uses it. Use `scale`, `rotate` or `translate` instead.
- All of CSS works except `@import` and addresses outside the theme.

### Scenes

`background.html` and `overlay.html` are normal pages, with canvas, WebGL and any library you include in the zip. They have a `theme` object to follow what happens in the app:

```js
theme.state            // { mode: 'dark', view: 'kanban', reducedMotion: false }
theme.layer            // 'background' or 'overlay'
theme.asset('img/bat.png')            // address of a file, for scripts
await theme.rects('column')           // [{ x, y, width, height }] of every part with that name
const stop = theme.on('task-moved', ({ column, from, done, priority }) => { /* ... */ })
```

- Events: `change` (a new `theme.state`), `pointer` (`{ x, y, down, touch }`), `task-created`, `task-moved`, `task-deleted` (`{ column, done, priority }`, with columns counted from 0), `event-created` and `event-deleted`. They happen whoever makes the change.
- In HTML and CSS, relative paths work as usual. In scripts use `theme.asset(path)` or `fetch(path)`. A script that imports other files has to be bundled into one.
- Leave the page transparent in the overlay, and do not set `color-scheme`, which makes it opaque.
- Respect `theme.state.reducedMotion`: some people get dizzy with movement.

### What themes can't do

- Scripts run isolated: they can't read or change the app, use the session, call the API or the network, or receive clicks and keys. A script with access to the page could act as anyone who opens the project.
- Nothing is loaded from other sites, because CSS that can do it can also send out what people type. Include the files in the zip.
- Account settings always have the normal look.
- Everyone can turn a theme off for themselves: with the button in the bottom left corner, which themes can't hide, in Themes, or by adding `?theme=off` to the address of the board. If a theme hangs the page while it starts, it is off the next time.

## Activity log

Every state change in OurKanban, whether it comes from the web app, the API, the WebSocket channel, an agent or the system, is recorded as an immutable activity entry. Entries record who did it (`actor`), through what (`source`: `WEB`, `API`, `WEBSOCKET`, `MCP`, `SYSTEM`), which key or OAuth app was used, the request id, and a before/after diff of changed fields.

Read it at project, working-group or user level (`GET /projects/{projectId}/activity`, ...). Members need the `ACTIVITY_VIEW` permission; API keys need `activity:read`. Retention is 365 days, exportable through `POST /projects/{projectId}/exports`.

## Export & import

A project can be downloaded as one JSON file and imported into another working group, account or server. In the web app: "Export" in the menu of a project, and "Import" in a working group you lead. With the API:

```bash
# 1. Export: poll the job until SUCCEEDED, then download result.file.url
curl -X POST https://<your-host>/api/v1/projects/prj_7Hq2/exports \
  -H "Authorization: Bearer $OKB_KEY" -H "Content-Type: application/json" -d '{"format":"JSON"}'

# 2. Upload it wherever you want the project
curl -X POST "https://<other-host>/api/v1/files/import?name=project.json" \
  -H "Authorization: Bearer $OTHER_KEY" -H "Content-Type: application/octet-stream" --data-binary @project.json

# 3. See what it has and who is in it, then import it
curl -X POST "https://<other-host>/api/v1/workgroups/wg_2/imports?dryRun=true" \
  -H "Authorization: Bearer $OTHER_KEY" -H "Content-Type: application/json" -d '{"fileId":"fil_31","source":"OURKANBAN"}'
```

### People

Nobody needs an account where a project is imported. Each person the file mentions becomes a temporary name (`placeholder: true`), so authors, assignees and comments read as they did. Pass `people` to say which of them are users of the group: the dry run suggests those with the same username, but does not assume it. Later, the leader can give a temporary name, with all it has, to a member: `POST /projects/{projectId}/members/{memberId}/assign`.

### The file

Objects look as they do in this API. Ids only mean something inside the file; importing gives everything a new one. New fields can be added without changing `format`, so ignore the ones you do not know.

```json
{
  "format": "ourkanban/v2",
  "exportedAt": "2026-12-24T09:00:00Z",
  "project": { "name": "Website relaunch", "description": null, "color": "#3b82f6",
               "structure": { "roles": [], "customFields": [], "settings": {} } },
  "columns": [ { "id": "col_1", "name": "To do", "isDone": false } ],
  "drawers": [ { "id": "drw_1", "name": "Sprint 1", "startDate": "2026-12-21", "endDate": "2027-01-04" } ],
  "labels": [ { "id": "lbl_1", "name": "bug", "color": "#ef4444" } ],
  "members": [ { "id": "mem_1", "displayName": "Ana", "username": "ana", "placeholder": false, "roles": ["Admin"] } ],
  "tasks": [ { "id": "tsk_1", "number": 1, "title": "Fix login bug", "columnId": "col_1", "drawerId": "drw_1",
               "authorId": "mem_1", "assigneeIds": ["mem_1"], "labelIds": ["lbl_1"], "blockedBy": [],
               "checklistItems": [], "comments": [], "attachments": [ { "fileId": "fil_1" } ], "watcherIds": [] } ],
  "events": [], "blackboards": [], "announcements": [], "themes": [],
  "files": [ { "id": "fil_1", "name": "log.txt", "mimeType": "text/plain", "size": 2, "data": "aGk=" } ]
}
```

- `files` holds images, PDFs, attachments and the packages of themes in base64.
- Imported themes are checked like an upload and none is active, whichever was. Activate one with `PUT /projects/{projectId}/theme`.
- Never in the file: email addresses, API keys, webhooks, the trash, and announcements sent only to some people.
- Roles are imported, but nobody gets one because of what a file says: members start with the default ones.
- The activity log is only exported if asked for, and never imported.
- Values that make no sense are left out and reported in `warnings`; a file that cannot be read fails with `422`.
- Files exported before this version (`ourkanban/v1`) can still be imported. At most 10,000 tasks, 10,000 events and 500 people.

## Using the API with LLM agents

The API is designed so an LLM agent can operate a project safely with minimal context. Recommended pattern:

- **Discover**: give the agent the Markdown export of this page (button at the top) or `GET /openapi.json`. Every endpoint has a unique `operationId` (shown next to each endpoint) that maps 1:1 to a tool name.
- **Orient** with `GET /projects/{projectId}/snapshot`: one compact call returning columns, drawers, tasks, members, labels and upcoming events, sized for a context window.
- **Check permissions** with `GET /projects/{projectId}/members/me` before planning actions; it returns your effective permissions.
- **Preview** with `?dryRun=true`, then **act** with an `Idempotency-Key` so retries never duplicate work.
- **Attribute**: send `OurKanban-Agent: <agent name>/<version>` and optionally `OurKanban-Agent-Reason: <short why>`. Both are stored in the activity log so humans can see what the agent did and why.
- **Batch** related changes with `POST /batch` (up to 50 operations, optionally atomic).
- **Stay scoped**: create a dedicated API key restricted to one project and only the scopes the agent needs.

### Sending files

A tool call can only carry text, so to send a .zip, an image, a PDF or a project to import: call `createUpload` with the file `name`, send the bytes to the `uploadUrl` it returns (`curl -T theme.zip "<uploadUrl>"`), and pass the `id` of the answer as `fileId` to `createTheme`, `attachToTask`, `createBlackboardElement` or `importProject`. The address works once, for 15 minutes, and needs no token. An agent that cannot make HTTP requests can use `uploadFile` with a public `url`, or with `content` in Base64 for small files.

### MCP server

OurKanban also exposes a Model Context Protocol server at `/api/v1/mcp` (Streamable HTTP transport). It publishes the same operations as MCP tools (named after `operationId`) and authenticates with OAuth or an API key. To use it from Claude, follow the "Connecting Claude" guide on this page. Clients without OAuth can send an API key:

```json
{
  "mcpServers": {
    "ourkanban": {
      "type": "http",
      "url": "https://<your-host>/api/v1/mcp",
      "headers": { "Authorization": "Bearer okb_live_..." }
    }
  }
}
```

## Models

### User

The authenticated user (`/me`). Other users are exposed as `PublicUser` (id, username, avatarUrl).

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `usr_` id. |
| `username` | string | Unique handle. |
| `email` | string | Only visible to the user themselves. |
| `emailVerified` | boolean |  |
| `avatarUrl` | string | null | Profile picture URL. |
| `avatarColor` | string | Fallback avatar colour. |
| `authProviders` | string[] | `LOCAL`, `GOOGLE`. |
| `locale` | string | BCP 47 language tag. |
| `timeZone` | string | IANA time zone, used for due-date reminders. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

### ApiKey

A personal API key. The `secret` is only returned once, on creation or rotation.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `key_` id. |
| `name` | string | Human label, e.g. "Claude agent". |
| `prefix` | string | First characters of the key, for identification (`okb_live_3f9c`). |
| `secret` | string | Full key. Only present in the create/rotate response. |
| `scopes` | string[] | Granted scopes. |
| `projectIds` | string[] | null | If set, the key only works on these projects. |
| `workGroupIds` | string[] | null | If set, the key only works inside these working groups. |
| `ipAllowlist` | string[] | null | Optional CIDR allowlist. |
| `expiresAt` | datetime | Optional expiry. |
| `lastUsedAt` | datetime | ISO 8601 UTC timestamp. |
| `lastUsedIp` | string | null |  |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

### WorkGroup

A team. Groups own projects and have a single leader.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `wg_` id. |
| `name` | string |  |
| `description` | string | null |  |
| `leaderId` | string | `usr_` id of the leader. |
| `memberCount` | integer |  |
| `projectCount` | integer |  |
| `myRole` | string | `LEADER` or `MEMBER`. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

### Invitation

An invitation for a user to join a working group.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `inv_` id. |
| `workGroupId` | string |  |
| `invitee` | PublicUser |  |
| `invitedBy` | PublicUser |  |
| `status` | string | `PENDING`, `ACCEPTED`, `DECLINED`, `REVOKED`, `EXPIRED`. |
| `createdAt` | datetime | ISO 8601 UTC timestamp. |
| `respondedAt` | datetime | ISO 8601 UTC timestamp. |
| `expiresAt` | datetime | ISO 8601 UTC timestamp. |

### Project

A kanban project inside a working group, with columns, tasks, calendar and blackboards.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `prj_` id. |
| `workGroupId` | string |  |
| `name` | string |  |
| `description` | string | null | Markdown. |
| `color` | string | null | Hex colour for the project card. |
| `archived` | boolean | Archived projects are read-only. |
| `settings` | object | `{ defaultColumnId, wipLimitsEnabled, allowGuestComments, ... }` |
| `counts` | object | `{ tasks, openTasks, members, events }` |
| `version` | integer | Optimistic-locking version, also sent as ETag. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

```json
{
  "id": "prj_7Hq2",
  "workGroupId": "wg_3Kd9",
  "name": "Website relaunch",
  "description": "Q1 redesign",
  "color": "#6366f1",
  "archived": false,
  "counts": {
    "tasks": 42,
    "openTasks": 17,
    "members": 5,
    "events": 3
  },
  "version": 12,
  "createdAt": "2026-11-02T10:00:00Z",
  "updatedAt": "2026-12-20T20:41:11Z"
}
```

### Member

A user's membership in a project, or a temporary name: someone an imported project mentions who has no account here.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `mem_` id. |
| `user` | PublicUser | null | `null` for a temporary name. |
| `placeholder` | boolean | Whether it is a temporary name. It can be the author or assignee of things, but has no roles or permissions. The leader can give what it has to a member with `assignTemporaryName`. |
| `displayName` | string | Per-project display name. |
| `avatarUrl` | string | null | Per-project avatar override. |
| `roleIds` | string[] |  |
| `permissions` | string[] | Effective permission codes (union of roles). |
| `joinedAt` | datetime | When they joined the project. `null` if not known. |

### Role

A named set of permissions inside a project (e.g. Leader, Member, Viewer).

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `rol_` id. |
| `name` | string |  |
| `permissions` | string[] | Permission codes, see `GET /permissions`. |
| `system` | boolean | Built-in roles cannot be deleted. |
| `memberCount` | integer |  |

### Column

A kanban column (status).

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `col_` id. |
| `name` | string |  |
| `position` | integer | 0-based order. |
| `color` | string | null |  |
| `wipLimit` | integer | null | Work-in-progress limit. |
| `isDone` | boolean | Tasks here count as completed. |
| `taskCount` | integer |  |
| `version` | integer | Optimistic-locking version, also sent as ETag. |

### Drawer

A named set of tasks, meant for a sprint. A task is in one drawer or in none, and keeps its column either way.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `drw_` id. |
| `name` | string | Up to 80 characters. Can be repeated. |
| `position` | integer | Order in the list of drawers. |
| `startDate` | date | null | First day of the sprint. |
| `endDate` | date | null | Last day of the sprint. |
| `taskCount` | integer | Tasks in the drawer. |
| `doneCount` | integer | How many of them are in a done column. |
| `version` | integer | Optimistic-locking version, also sent as ETag. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

```json
{
  "id": "drw_3",
  "name": "Sprint 3",
  "position": 2,
  "startDate": "2027-01-04",
  "endDate": "2027-01-17",
  "taskCount": 12,
  "doneCount": 5,
  "version": 1,
  "createdAt": "2026-12-24T09:12:00Z",
  "updatedAt": "2026-12-24T09:12:00Z"
}
```

### Task

A card on the board.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `tsk_` id. |
| `number` | integer | Human-friendly per-project number (`#42`). |
| `projectId` | string |  |
| `columnId` | string |  |
| `drawerId` | string | null | `drw_` id of its drawer, or null when it is in none. |
| `position` | number | Order inside the column (fractional index). |
| `title` | string |  |
| `description` | string | null | Markdown. |
| `priority` | string | `LOW`, `MEDIUM`, `HIGH`, `CRITICAL`. |
| `startDate` | date | null |  |
| `endDate` | date | null | Due date. |
| `assigneeIds` | string[] | `mem_` ids. Currently max 1 in the web app. |
| `authorId` | string | `mem_` id of the creator. |
| `labelIds` | string[] |  |
| `estimate` | number | null | Story points or hours (project setting). |
| `checklist` | object | `{ total, done }` summary. |
| `commentCount` | integer |  |
| `attachmentCount` | integer |  |
| `blockedBy` | string[] | Task ids this task depends on. |
| `customFields` | object | Key/value custom fields defined by the project. |
| `completedAt` | datetime | ISO 8601 UTC timestamp. |
| `archived` | boolean |  |
| `version` | integer | Optimistic-locking version, also sent as ETag. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

```json
{
  "id": "tsk_88",
  "number": 42,
  "projectId": "prj_7Hq2",
  "columnId": "col_doing",
  "drawerId": "drw_3",
  "position": 1024.5,
  "title": "Fix login bug",
  "description": "Google sign-in loops on Safari.",
  "priority": "HIGH",
  "startDate": "2026-12-18",
  "endDate": "2026-12-22",
  "assigneeIds": [
    "mem_5"
  ],
  "authorId": "mem_1",
  "labelIds": [
    "lbl_bug"
  ],
  "checklist": {
    "total": 3,
    "done": 1
  },
  "commentCount": 2,
  "blockedBy": [],
  "archived": false,
  "version": 7,
  "createdAt": "2026-12-18T09:12:00Z",
  "updatedAt": "2026-12-20T20:41:11Z"
}
```

### Label

A coloured tag that can be applied to tasks.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `lbl_` id. |
| `name` | string |  |
| `color` | string | Hex colour. |

### Comment

A comment on a task. Supports Markdown and `@mentions`.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `cmt_` id. |
| `taskId` | string |  |
| `authorId` | string | `mem_` id. |
| `body` | string | Markdown. |
| `mentions` | string[] | Mentioned `mem_` ids. |
| `parentId` | string | null | For threaded replies. |
| `reactions` | object | `{ "👍": ["mem_1"] }` |
| `editedAt` | datetime | ISO 8601 UTC timestamp. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

### ChecklistItem

A sub-step of a task.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `chk_` id. |
| `text` | string |  |
| `done` | boolean |  |
| `position` | integer |  |
| `assigneeId` | string | null |  |

### Event

A calendar event (meeting, milestone, deadline...).

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `evt_` id. |
| `projectId` | string |  |
| `type` | string | `MEETING`, `MILESTONE`, `DEADLINE`, `REMINDER`, `OTHER`. |
| `title` | string |  |
| `description` | string | null |  |
| `startsAt` | datetime | ISO 8601 UTC timestamp. |
| `endsAt` | datetime | ISO 8601 UTC timestamp. |
| `allDay` | boolean |  |
| `location` | string | null | Place or meeting URL. |
| `recurrence` | string | null | RFC 5545 RRULE, e.g. `FREQ=WEEKLY;BYDAY=MO`. |
| `attendeeIds` | string[] | `mem_` ids. |
| `authorId` | string |  |
| `linkedTaskIds` | string[] |  |
| `version` | integer | Optimistic-locking version, also sent as ETag. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

### Blackboard

A free-form grid canvas. Every project has at least one, and exactly one is the main one.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `bb_` id. |
| `name` | string | Up to 80 characters. |
| `main` | boolean | True for the one that opens first. It cannot be deleted. |
| `bounds` | object | `{ minRow, maxRow, minCol, maxCol }` |
| `elementCount` | integer |  |
| `childBlackboardIds` | string[] | Blackboards placed on this one. Ids only: two blackboards may contain each other, so keep track of visited ids when walking them. |
| `createdById` | string | null | Null for blackboards created automatically. |
| `version` | integer | Optimistic-locking version, also sent as ETag. |

### BlackboardElement

A sticky note, image, PDF, link or reference placed on a blackboard grid. A reference can point to another blackboard.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `el_` id. |
| `blackboardId` | string | The blackboard it is on. |
| `type` | string | `TEXT`, `IMAGE`. |
| `attachmentType` | string | `NONE`, `PDF`, `IMAGE`, `LINK`, `TASK_REFERENCE`, `EVENT_REFERENCE`, `BLACKBOARD_REFERENCE`. |
| `row` | integer | null | Null when staged (not yet placed). |
| `col` | integer | null |  |
| `shelfPosition` | integer | null | Order among the staged elements, then by id. Null when placed. |
| `width` | integer | In grid cells. |
| `height` | integer |  |
| `text` | string | null |  |
| `fileId` | string | null | Image or PDF file. |
| `link` | object | null | `{ url, title, description, imageUrl }` preview. |
| `reference` | object | null | `{ type: "TASK" | "EVENT" | "BLACKBOARD", id }` |
| `creatorId` | string |  |
| `version` | integer | Optimistic-locking version, also sent as ETag. |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

### Theme

A theme uploaded to a project. Its files never change.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `thm_` id. |
| `projectId` | string |  |
| `name` | string |  |
| `description` | string | null |  |
| `active` | boolean | Whether the project shows it now. |
| `uploadedById` | string | null | `mem_` id. |
| `uploadedBy` | string | null | Their name when they uploaded it. |
| `size` | integer | Bytes of the .zip. |
| `sha256` | string |  |
| `mode` | string | null | `light`, `dark` or null. This and the fields below only come when reading one theme. |
| `styles` | string[] | Stylesheets, in order. |
| `background` | string | null | Page shown behind the app. |
| `overlay` | string | null | Page shown in front of the app. |
| `preview` | string | null | Image of the theme. |
| `files` | object[] | `{ path, mimeType, size }`. |
| `downloadUrl` | string | Address of the .zip, valid for an hour without a token. |
| `createdAt` | datetime | ISO 8601 UTC timestamp. |
| `lastActivatedAt` | datetime | Last time it was chosen. |

### File

An uploaded file (avatar, attachment, blackboard image/PDF).

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `fil_` id. |
| `name` | string | Original file name. |
| `mimeType` | string |  |
| `size` | integer | Bytes. |
| `url` | string | Download URL (short-lived signed URL for private files). |
| `thumbnailUrl` | string | null |  |
| `createdAt` | datetime | ISO 8601 UTC timestamp. |
| `expiresAt` | datetime | When it will be deleted, for exports and files uploaded to import. Attaching it to a task keeps it. `null` for the rest. |

### Notification

An item in a user's inbox: mentions, assignments, invitations, announcements, reminders.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `ntf_` id. |
| `kind` | string | `MENTION`, `ASSIGNED`, `DUE_SOON`, `INVITATION`, `ANNOUNCEMENT`, `COMMENT`, ... |
| `title` | string |  |
| `body` | string | null |  |
| `projectId` | string | null |  |
| `subject` | object | null | `{ type, id }` of the related object. |
| `read` | boolean |  |
| `createdAt` | datetime | ISO 8601 UTC timestamp. |

### ActivityEntry

An immutable record of one change. The basis of the audit log, webhooks and realtime events.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `act_` id. |
| `event` | string | Event type, e.g. `task.moved`. |
| `occurredAt` | datetime | ISO 8601 UTC timestamp. |
| `actor` | object | `{ type: USER | API_KEY | OAUTH_APP | SYSTEM, userId, apiKeyId, appId, agent, agentReason }` |
| `source` | string | `WEB`, `API`, `WEBSOCKET`, `MCP`, `WEBHOOK_RETRY`, `SYSTEM`. |
| `workGroupId` | string | null |  |
| `projectId` | string | null |  |
| `subject` | object | `{ type, id, label }` of the changed object. |
| `changes` | object | `{ field: { from, to } }` diff. |
| `requestId` | string |  |
| `ip` | string | null | Only visible to group leaders. |
| `userAgent` | string | null |  |

```json
{
  "id": "act_01JF3QZ",
  "event": "task.moved",
  "occurredAt": "2026-12-20T21:05:31Z",
  "actor": {
    "type": "API_KEY",
    "userId": "usr_12",
    "apiKeyId": "key_4",
    "agent": "claude-agent/1.0",
    "agentReason": "Sprint cleanup"
  },
  "source": "API",
  "projectId": "prj_7Hq2",
  "subject": {
    "type": "TASK",
    "id": "tsk_88",
    "label": "#42 Fix login bug"
  },
  "changes": {
    "columnId": {
      "from": "col_doing",
      "to": "col_done"
    }
  },
  "requestId": "req_01JF3Q"
}
```

### Webhook

An HTTPS endpoint that receives events.

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `whk_` id. |
| `url` | string | HTTPS URL. |
| `events` | string[] | Patterns, e.g. `["task.*", "event.created"]`. |
| `projectIds` | string[] | null | Limit to projects; null = all accessible. |
| `secret` | string | Signing secret, only returned on create/rotate. |
| `active` | boolean |  |
| `lastDelivery` | object | null | `{ status, at }` |
| `createdAt` | datetime | When the object was created. `null` on old objects whose date was never recorded. |
| `updatedAt` | datetime | Last modification. `null` if not known. |

### Job

A long-running asynchronous operation (export, import, bulk change, duplication).

| Field | Type | Description |
| --- | --- | --- |
| `id` | string | `job_` id. |
| `kind` | string | `EXPORT`, `IMPORT`, `DUPLICATE`, `BULK`. |
| `status` | string | `QUEUED`, `RUNNING`, `SUCCEEDED`, `FAILED`, `CANCELLED`. |
| `progress` | number | 0-1. |
| `result` | object | null | e.g. `{ fileId, file, omittedFiles }` or `{ projectId, warnings }`. |
| `error` | Problem | null |  |
| `createdAt` | datetime | ISO 8601 UTC timestamp. |
| `finishedAt` | datetime | ISO 8601 UTC timestamp. |

## Endpoints

### Meta & discovery

Service information, the machine-readable spec and health. Useful as the first call of an agent.

#### `GET /`

**API version, links and server capabilities**  
operationId: `getApiInfo` · scope: `public`

Returns: `200`
```json
{
  "name": "OurKanban API",
  "version": "1.6.0",
  "openapi": "/api/v1/openapi.json",
  "mcp": "/api/v1/mcp",
  "docs": "/docs/api"
}
```

#### `GET /openapi.json`

**OpenAPI 3.1 document of this API**  
operationId: `getOpenApi` · scope: `public`

Returns: `200`

#### `GET /health`

**Liveness / readiness check**  
operationId: `getHealth` · scope: `public`

Returns: `200`
```json
{
  "status": "ok"
}
```

#### `GET /changelog`

**API changes and deprecations**  
operationId: `getChangelog` · scope: `public`

Returns: `200`

#### `GET /auth/whoami`

**Describe the current token: user, token type, scopes, restrictions, rate limit**  
operationId: `whoAmI` · scope: `any`

Returns: `200`
```json
{
  "userId": "usr_12",
  "tokenType": "API_KEY",
  "apiKeyId": "key_4",
  "scopes": [
    "tasks:write"
  ],
  "projectIds": [
    "prj_7Hq2"
  ]
}
```

#### `POST /mcp`

**Model Context Protocol server (Streamable HTTP)**  
operationId: `mcpEndpoint` · scope: `any`

Exposes every operation in this reference as an MCP tool. See the "Using the API with LLM agents" guide.

Returns: `200`

### API keys

Create and manage personal API keys. Requires a session token or a key with `keys:manage`.

#### `GET /api-keys`

**List your API keys**  
operationId: `listApiKeys` · scope: `keys:manage` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` ApiKey[]

#### `POST /api-keys`

**Create an API key**  
operationId: `createApiKey` · scope: `keys:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `name` | body | string | yes | Label. |
| `scopes` | body | string[] | yes | Scopes to grant. |
| `projectIds` | body | string[] |  | Restrict to projects. |
| `workGroupIds` | body | string[] |  | Restrict to working groups. |
| `expiresAt` | body | datetime |  | Optional expiry. |
| `ipAllowlist` | body | string[] |  | CIDR ranges. |

Request example:
```json
{
  "name": "Claude agent",
  "scopes": [
    "read",
    "tasks:write"
  ],
  "projectIds": [
    "prj_7Hq2"
  ],
  "expiresAt": "2027-06-30T00:00:00Z"
}
```

Returns: `201` ApiKey (with secret)
```json
{
  "id": "key_4",
  "name": "Claude agent",
  "prefix": "okb_live_3f9c",
  "secret": "okb_live_3f9c...(shown once)",
  "scopes": [
    "read",
    "tasks:write"
  ]
}
```

#### `GET /api-keys/{keyId}`

**Get a key (without secret)**  
operationId: `getApiKey` · scope: `keys:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `keyId` | path | string | yes | ID |

Returns: `200` ApiKey

#### `PATCH /api-keys/{keyId}`

**Rename, change scopes, restrictions or expiry**  
operationId: `updateApiKey` · scope: `keys:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `keyId` | path | string | yes | ID |
| `name` | body | string |  |  |
| `scopes` | body | string[] |  | Replaces them. |
| `projectIds` | body | string[] |  | `null` for no restriction. |
| `workGroupIds` | body | string[] |  | `null` for no restriction. |
| `expiresAt` | body | datetime | null |  |  |
| `ipAllowlist` | body | string[] |  | CIDR ranges. |

Returns: `200` ApiKey

#### `POST /api-keys/{keyId}/rotate`

**Issue a new secret; the old one keeps working for `graceSeconds`**  
operationId: `rotateApiKey` · scope: `keys:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `keyId` | path | string | yes | ID |
| `graceSeconds` | body | integer |  | 0-86400. Default 0. |

Returns: `200` ApiKey (with secret)

#### `DELETE /api-keys/{keyId}`

**Revoke a key immediately**  
operationId: `revokeApiKey` · scope: `keys:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `keyId` | path | string | yes | ID |

Returns: `204`

#### `GET /api-keys/{keyId}/usage`

**Request counts, errors and last calls of a key**  
operationId: `getApiKeyUsage` · scope: `keys:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `keyId` | path | string | yes | ID |
| `from` | query | datetime |  |  |
| `to` | query | datetime |  |  |
| `granularity` | query | string |  | `hour` or `day`. |

Returns: `200`

#### `GET /oauth/grants`

**Third-party apps you have authorized**  
operationId: `listOAuthGrants` · scope: `keys:manage` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200`

#### `DELETE /oauth/grants/{grantId}`

**Revoke an app's access**  
operationId: `revokeOAuthGrant` · scope: `keys:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `grantId` | path | string | yes | ID |

Returns: `204`

### Me & users

Your profile, preferences and avatar, and lookups of other users.

#### `GET /me`

**Get your profile**  
operationId: `getMe` · scope: `profile:read`

Returns: `200` User

#### `PATCH /me`

**Update username, locale, time zone**  
operationId: `updateMe` · scope: `profile:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `username` | body | string |  |  |
| `locale` | body | string |  |  |
| `timeZone` | body | string |  |  |

Returns: `200` User

#### `POST /me/password`

**Change or set your password (revokes other sessions)**  
operationId: `changePassword` · scope: `profile:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `currentPassword` | body | string |  | Required if a password is set. |
| `newPassword` | body | string | yes |  |

Returns: `204`

#### `PUT /me/avatar`

**Upload a profile picture (multipart `file`, or JSON with a `fileId`; PNG/JPEG/WebP, max 2 MB)**  
operationId: `uploadAvatar` · scope: `profile:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `fileId` | body | string | yes | An image uploaded to `/files`. |

Returns: `200` User

#### `DELETE /me/avatar`

**Remove your profile picture**  
operationId: `deleteAvatar` · scope: `profile:write`

Returns: `204`

#### `GET /me/preferences`

**UI and notification preferences**  
operationId: `getPreferences` · scope: `profile:read`

Returns: `200`

#### `PATCH /me/preferences`

**Update preferences (theme, email digests, notification channels)**  
operationId: `updatePreferences` · scope: `profile:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `theme` | body | string |  | `LIGHT`, `DARK` or `SYSTEM`. |
| `emailDigest` | body | string |  | `NONE`, `DAILY` or `WEEKLY`. |
| `notifications` | body | object |  | Channels by kind: `{ "COMMENT": ["IN_APP", "EMAIL"] }`. |

Returns: `200`

#### `GET /me/tasks`

**Tasks assigned to you across all projects**  
operationId: `listMyTasks` · scope: `tasks:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `status` | query | string |  | `OPEN`, `DONE`, `ALL`. |
| `dueBefore` | query | date |  |  |
| `projectId` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Task[]

#### `GET /me/personal-space`

**Your personal board: the columns of all your projects and how you arranged them**  
operationId: `getPersonalSpace` · scope: `projects:read`

Read the tasks themselves with `listTasks` or `listMyTasks`. `layout` is `null` until you arrange the board; columns in neither a lane nor `hiddenColumnIds`, such as new ones, are placed by the web app. Not available to API keys restricted to some projects or groups.

Returns: `200`
```json
{
  "projects": [
    {
      "id": "prj_7Hq2",
      "name": "Website relaunch",
      "color": "#3b82f6",
      "workGroupName": "Design",
      "columns": [
        {
          "id": "col_todo",
          "name": "To do",
          "position": 0
        }
      ]
    }
  ],
  "layout": {
    "lanes": [
      {
        "name": "Now",
        "columnIds": [
          "col_todo"
        ]
      }
    ],
    "hiddenColumnIds": []
  }
}
```

#### `PUT /me/personal-space/layout`

**Arrange your personal board**  
operationId: `updatePersonalSpaceLayout` · scope: `projects:write`

Replaces the whole layout and returns the personal space. Columns that are repeated or not in your projects are left out.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `lanes` | body | object[] | yes | 1-500 lanes, in order: `{ name, columnIds }`. `name` is at most 60 characters and can be `null`. |
| `hiddenColumnIds` | body | string[] |  | Columns to leave out. |

Request example:
```json
{
  "lanes": [
    {
      "name": "Now",
      "columnIds": [
        "col_todo",
        "col_doing"
      ]
    }
  ],
  "hiddenColumnIds": [
    "col_done"
  ]
}
```

Returns: `200`

#### `DELETE /me/personal-space/layout`

**Go back to the default arrangement**  
operationId: `resetPersonalSpaceLayout` · scope: `projects:write`

Returns: `204`

#### `GET /me/sessions`

**Active browser sessions**  
operationId: `listMySessions` · scope: `profile:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200`

#### `POST /me/sessions/revoke-all`

**Sign out everywhere (bumps token version)**  
operationId: `revokeAllSessions` · scope: `profile:write`

Returns: `204`

#### `DELETE /me`

**Schedule account deletion (7-day grace period)**  
operationId: `deleteMe` · scope: `admin`

Returns: `202`

#### `POST /me/cancel-deletion`

**Cancel a scheduled account deletion**  
operationId: `cancelAccountDeletion` · scope: `admin`

Returns: `200`

#### `GET /users/{userId}`

**Public profile of a user you share a group with**  
operationId: `getUser` · scope: `profile:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `userId` | path | string | yes | ID |

Returns: `200` PublicUser

#### `GET /users`

**Search users by username or email to invite them**  
operationId: `searchUsers` · scope: `workgroups:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `q` | query | string | yes | Search text, min 2 chars. |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` PublicUser[]

### Working groups

Teams that own projects. The leader manages membership and projects.

#### `GET /workgroups`

**List the groups you belong to**  
operationId: `listWorkGroups` · scope: `workgroups:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `role` | query | string |  | `LEADER` or `MEMBER`. |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` WorkGroup[]

#### `POST /workgroups`

**Create a group (you become leader)**  
operationId: `createWorkGroup` · scope: `workgroups:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `name` | body | string | yes |  |
| `description` | body | string |  |  |

Returns: `201` WorkGroup

#### `GET /workgroups/{workGroupId}`

**Get a group**  
operationId: `getWorkGroup` · scope: `workgroups:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |

Returns: `200` WorkGroup

#### `PATCH /workgroups/{workGroupId}`

**Rename or edit description (leader)**  
operationId: `updateWorkGroup` · scope: `workgroups:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `name` | body | string |  |  |
| `description` | body | string | null |  |  |

Returns: `200` WorkGroup

#### `DELETE /workgroups/{workGroupId}`

**Delete a group and all its projects (leader)**  
operationId: `deleteWorkGroup` · scope: `admin` · dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `202` Job

#### `POST /workgroups/{workGroupId}/transfer`

**Make another member the leader**  
operationId: `transferWorkGroup` · scope: `admin`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `userId` | body | string | yes |  |

Returns: `200` WorkGroup

#### `GET /workgroups/{workGroupId}/members`

**List group members**  
operationId: `listWorkGroupMembers` · scope: `workgroups:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` PublicUser[]

#### `DELETE /workgroups/{workGroupId}/members/{userId}`

**Remove a member (leader)**  
operationId: `removeWorkGroupMember` · scope: `workgroups:write` · dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `userId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `POST /workgroups/{workGroupId}/leave`

**Leave a group (leaders must transfer first)**  
operationId: `leaveWorkGroup` · scope: `workgroups:write`

When its only member leaves, the group is deleted. If it still has projects the answer is `409`: delete them first.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |

Returns: `204`

#### `GET /workgroups/{workGroupId}/invitations`

**Pending and past invitations of a group**  
operationId: `listWorkGroupInvitations` · scope: `workgroups:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `status` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Invitation[]

#### `POST /workgroups/{workGroupId}/invitations`

**Invite users by user id, username or email**  
operationId: `createInvitation` · scope: `workgroups:write` · idempotent, bulk

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `invitees` | body | string[] | yes | User ids, usernames or emails. |
| `message` | body | string |  | Optional note. |
| `projectIds` | body | string[] |  | Projects to add them to on acceptance. |

Returns: `201` Invitation[]

#### `DELETE /workgroups/{workGroupId}/invitations/{invitationId}`

**Cancel a pending invitation**  
operationId: `revokeInvitation` · scope: `workgroups:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `invitationId` | path | string | yes | ID |

Returns: `204`

#### `GET /me/invitations`

**Invitations sent to you**  
operationId: `listMyInvitations` · scope: `workgroups:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Invitation[]

#### `POST /me/invitations/{invitationId}/accept`

**Accept an invitation**  
operationId: `acceptInvitation` · scope: `workgroups:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `invitationId` | path | string | yes | ID |

Returns: `200` WorkGroup

#### `POST /me/invitations/{invitationId}/decline`

**Decline an invitation**  
operationId: `declineInvitation` · scope: `workgroups:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `invitationId` | path | string | yes | ID |

Returns: `204`

#### `GET /workgroups/{workGroupId}/projects`

**Projects of a group**  
operationId: `listWorkGroupProjects` · scope: `projects:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `archived` | query | boolean |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Project[]

### Projects

Create, configure, archive, duplicate, export and import projects.

#### `GET /projects`

**All projects you can access**  
operationId: `listProjects` · scope: `projects:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | query | string |  |  |
| `archived` | query | boolean |  | Default false. |
| `q` | query | string |  | Name search. |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Project[]

#### `POST /workgroups/{workGroupId}/projects`

**Create a project (optionally from a template)**  
operationId: `createProject` · scope: `projects:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `name` | body | string | yes |  |
| `description` | body | string |  |  |
| `color` | body | string |  |  |
| `templateId` | body | string |  | Start from a template (columns, labels, roles). |
| `columns` | body | string[] |  | Initial column names. Default: To do, Doing, Done. |
| `memberUserIds` | body | string[] |  | Group members to add. |

Request example:
```json
{
  "name": "Website relaunch",
  "columns": [
    "Backlog",
    "Doing",
    "Review",
    "Done"
  ]
}
```

Returns: `201` Project

#### `GET /projects/{projectId}`

**Get a project**  
operationId: `getProject` · scope: `projects:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `expand` | query | string |  | `columns,members,labels,roles` |

Returns: `200` Project

#### `PATCH /projects/{projectId}`

**Update name, description, colour or settings**  
operationId: `updateProject` · scope: `projects:write` · concurrency

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `name` | body | string |  |  |
| `description` | body | string | null |  | Markdown. |
| `color` | body | string | null |  | Like `#3b82f6`. |
| `archived` | body | boolean |  |  |
| `settings` | body | object |  | `{ defaultColumnId, wipLimitsEnabled, allowGuestComments, estimateUnit }`, with `estimateUnit` `POINTS` or `HOURS`. What you leave out does not change. |

Returns: `200` Project

#### `DELETE /projects/{projectId}`

**Permanently delete a project**  
operationId: `deleteProject` · scope: `admin` · dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `POST /projects/{projectId}/archive`

**Archive (read-only)**  
operationId: `archiveProject` · scope: `projects:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Project

#### `POST /projects/{projectId}/unarchive`

**Restore an archived project**  
operationId: `unarchiveProject` · scope: `projects:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Project

#### `POST /projects/{projectId}/duplicate`

**Copy a project, optionally with tasks/events/blackboards**  
operationId: `duplicateProject` · scope: `projects:write` · async, idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `name` | body | string | yes |  |
| `workGroupId` | body | string |  | Target group. |
| `include` | body | string[] |  | `tasks`, `events`, `blackboard` (all blackboards), `labels`, `themes` (none is active in the copy) and `members`. Default: all but `members`. With `members`, authors and assignees stay the same, under a temporary name if they are not in the target group; without it, everything becomes yours and unassigned. |

Returns: `202` Job

#### `POST /projects/{projectId}/move`

**Move the project to another working group**  
operationId: `moveProject` · scope: `admin`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `workGroupId` | body | string | yes |  |

Returns: `200` Project

#### `GET /projects/{projectId}/snapshot`

**Compact full view of the board for agents**  
operationId: `getProjectSnapshot` · scope: `projects:read`

Returns project, columns (with ordered task summaries), drawers, members, labels and the next 14 days of events in one call. Use `detail=full` to include descriptions.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `detail` | query | string |  | `summary` (default) or `full`. |
| `includeDone` | query | boolean |  | Include tasks in done columns. Default false. |

Returns: `200`
```json
{
  "project": {
    "id": "prj_7Hq2",
    "name": "Website relaunch"
  },
  "columns": [
    {
      "id": "col_todo",
      "name": "To do",
      "tasks": [
        {
          "id": "tsk_88",
          "number": 42,
          "title": "Fix login bug",
          "priority": "HIGH",
          "assignee": "ana",
          "endDate": "2026-12-22",
          "drawerId": "drw_3"
        }
      ]
    }
  ],
  "drawers": [
    {
      "id": "drw_3",
      "name": "Sprint 3",
      "startDate": "2027-01-04",
      "endDate": "2027-01-17",
      "taskCount": 12,
      "doneCount": 5
    }
  ],
  "members": [
    {
      "id": "mem_5",
      "displayName": "ana",
      "roles": [
        "Member"
      ]
    }
  ],
  "labels": [
    {
      "id": "lbl_bug",
      "name": "bug"
    }
  ],
  "upcomingEvents": [
    {
      "id": "evt_3",
      "title": "Sprint review",
      "startsAt": "2026-12-23T10:00:00Z"
    }
  ]
}
```

#### `GET /projects/{projectId}/stats`

**Throughput, cycle time, overdue and workload metrics**  
operationId: `getProjectStats` · scope: `projects:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `from` | query | date |  |  |
| `to` | query | date |  |  |
| `groupBy` | query | string |  | `day`, `week`, `assignee`, `label`. |

Returns: `200`

#### `POST /projects/{projectId}/exports`

**Export as JSON, CSV or ICS (async)**  
operationId: `exportProject` · scope: `projects:read` · async

`JSON` is the whole project, and `importProject` can read it back here or on another server. The file is private to you and deleted after 24 hours. The job result is `{ fileId, file, exported, omittedFiles }`: `omittedFiles` names the images, PDFs and attachments that did not fit (68 MB in total). See "Export & import".

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `format` | body | string | yes | `JSON`, `CSV` (tasks), `ICS` (calendar). |
| `include` | body | string[] |  | For `JSON`: `tasks`, `events`, `blackboard`, `files`, `announcements`, `themes`, `activity`. Default: all but `activity`, which needs `ACTIVITY_VIEW`. |

Returns: `202` Job

#### `POST /workgroups/{workGroupId}/imports`

**Create a project from an OurKanban JSON export, CSV or Trello/Jira export file**  
operationId: `importProject` · scope: `projects:write` · async, dry-run

Only the group leader. With `dryRun=true` it answers `{ wouldCreate, people }`, where `people` lists everyone the file mentions as `{ id, name, username, suggestedUserId }`. The job result is `{ projectId, created, warnings }`: `warnings` says what was left out, such as links that are not web addresses.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `fileId` | body | string | yes | A file uploaded with `createUpload`, `/files/import` or `/files`. |
| `source` | body | string | yes | `OURKANBAN`, `CSV`, `TRELLO`, `JIRA`. |
| `name` | body | string |  | Name of the new project. Default: the one in the file. |
| `people` | body | object |  | Which user of the group each person in the file is: `{ "mem_3": "usr_12" }`. The rest become temporary names. |
| `mapping` | body | object |  | Column/field mapping for CSV. |

Request example:
```json
{
  "fileId": "fil_31",
  "source": "OURKANBAN",
  "people": {
    "mem_3": "usr_12"
  }
}
```

Returns: `202` Job

#### `GET /templates`

**Built-in and saved project templates**  
operationId: `listTemplates` · scope: `projects:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200`

#### `POST /projects/{projectId}/save-as-template`

**Save the project structure as a reusable template**  
operationId: `saveAsTemplate` · scope: `projects:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `name` | body | string | yes |  |

Returns: `200`

#### `GET /projects/{projectId}/custom-fields`

**Custom task field definitions**  
operationId: `getCustomFields` · scope: `projects:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200`

#### `PUT /projects/{projectId}/custom-fields`

**Replace custom field definitions (`text`, `number`, `date`, `select`, `user`, `url`)**  
operationId: `putCustomFields` · scope: `projects:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `fields` | body | object[] | yes | Definitions: `{ key, name, type, options }`. |

Returns: `200`

### Members, roles & permissions

Who is in a project and what they can do.

#### `GET /permissions`

**Catalog of permission codes**  
operationId: `listPermissions` · scope: `members:read`

Returns: `200`
```json
{
  "data": [
    "PROJECT_VIEW",
    "PROJECT_EDIT",
    "PROJECT_DELETE",
    "TASK_CREATE",
    "TASK_EDIT",
    "TASK_DELETE",
    "COLUMN_MANAGE",
    "LABEL_MANAGE",
    "COMMENT_CREATE",
    "EVENT_CREATE",
    "EVENT_EDIT",
    "EVENT_DELETE",
    "BLACKBOARD_EDIT",
    "MEMBER_ADD",
    "MEMBER_REMOVE",
    "ROLE_MANAGE",
    "ANNOUNCEMENT_CREATE",
    "ACTIVITY_VIEW",
    "WEBHOOK_MANAGE"
  ]
}
```

#### `GET /projects/{projectId}/members`

**List project members**  
operationId: `listMembers` · scope: `members:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `roleId` | query | string |  |  |
| `q` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Member[]

#### `GET /projects/{projectId}/members/me`

**Your membership and effective permissions**  
operationId: `getMyMembership` · scope: `members:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Member

#### `POST /projects/{projectId}/members`

**Add working-group users to the project**  
operationId: `addMembers` · scope: `members:write` · bulk, idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `userIds` | body | string[] | yes |  |
| `roleIds` | body | string[] |  | Default: the project default role. |

Returns: `201` Member[]

#### `GET /projects/{projectId}/members/{memberId}`

**Get a member**  
operationId: `getMember` · scope: `members:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `memberId` | path | string | yes | ID |

Returns: `200` Member

#### `PATCH /projects/{projectId}/members/{memberId}`

**Change display name, avatar or roles**  
operationId: `updateMember` · scope: `members:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `memberId` | path | string | yes | ID |
| `displayName` | body | string |  |  |
| `avatarUrl` | body | string | null |  | https address of an image. |
| `roleIds` | body | string[] |  | Replaces the role set. |

Returns: `200` Member

#### `POST /projects/{projectId}/members/{memberId}/assign`

**Give everything under a temporary name to a member**  
operationId: `assignTemporaryName` · scope: `members:write` · dry-run

Only the group leader, and only for members with `placeholder: true`. Their tasks, authorship, comments, mentions, reactions, events, attendance, blackboard elements, attachments and custom fields pass to the other member, and the temporary name disappears. It cannot be undone: preview it with `dryRun=true`.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `memberId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `toMemberId` | body | string | yes | Another member of the project. |

Returns: `200`
```json
{
  "member": {
    "id": "mem_5",
    "displayName": "ana"
  },
  "passedOn": {
    "tasksAssigned": 4,
    "tasksCreated": 7,
    "events": 1,
    "comments": 12,
    "blackboardElements": 3
  }
}
```

#### `DELETE /projects/{projectId}/members/{memberId}`

**Remove a member (their tasks become unassigned or reassigned)**  
operationId: `removeMember` · scope: `members:write` · dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `memberId` | path | string | yes | ID |
| `reassignTo` | query | string |  | `mem_` id to receive their tasks. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `POST /projects/{projectId}/leave`

**Leave the project**  
operationId: `leaveProject` · scope: `members:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `204`

#### `GET /projects/{projectId}/roles`

**Roles of a project**  
operationId: `listRoles` · scope: `members:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Role[]

#### `POST /projects/{projectId}/roles`

**Create a custom role**  
operationId: `createRole` · scope: `members:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `name` | body | string | yes |  |
| `permissions` | body | string[] | yes |  |

Returns: `201` Role

#### `PATCH /projects/{projectId}/roles/{roleId}`

**Rename or change permissions**  
operationId: `updateRole` · scope: `members:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `roleId` | path | string | yes | ID |
| `name` | body | string |  |  |
| `permissions` | body | string[] |  | Replaces them. See `listPermissions`. |

Returns: `200` Role

#### `DELETE /projects/{projectId}/roles/{roleId}`

**Delete a custom role**  
operationId: `deleteRole` · scope: `members:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `roleId` | path | string | yes | ID |
| `replaceWith` | query | string |  | Role for its members. |

Returns: `204`

### Columns

Kanban columns (statuses) of a project.

#### `GET /projects/{projectId}/columns`

**List columns in order**  
operationId: `listColumns` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Column[]

#### `POST /projects/{projectId}/columns`

**Add a column**  
operationId: `createColumn` · scope: `tasks:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `name` | body | string | yes |  |
| `position` | body | integer |  | Default: last. |
| `color` | body | string |  |  |
| `wipLimit` | body | integer |  |  |
| `isDone` | body | boolean |  |  |

Returns: `201` Column

#### `GET /projects/{projectId}/columns/{columnId}`

**Get a column**  
operationId: `getColumn` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `columnId` | path | string | yes | ID |

Returns: `200` Column

#### `PATCH /projects/{projectId}/columns/{columnId}`

**Rename, recolour, set WIP limit or done flag**  
operationId: `updateColumn` · scope: `tasks:write` · concurrency

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `columnId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `name` | body | string |  |  |
| `position` | body | integer |  | From 0. |
| `color` | body | string | null |  | Like `#3b82f6`. |
| `wipLimit` | body | integer | null |  |  |
| `isDone` | body | boolean |  | Whether its tasks count as finished. |

Returns: `200` Column

#### `DELETE /projects/{projectId}/columns/{columnId}`

**Delete a column**  
operationId: `deleteColumn` · scope: `tasks:write` · dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `columnId` | path | string | yes | ID |
| `moveTasksTo` | query | string |  | Column to receive its tasks. Required if not empty. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `PUT /projects/{projectId}/columns/order`

**Set the full column order**  
operationId: `reorderColumns` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `columnIds` | body | string[] | yes | All column ids in the new order. |

Returns: `200` Column[]

### Drawers

Sets of tasks inside a project, for example one per sprint. Put a task in a drawer with its `drawerId` (`updateTask`, `createTask` or `bulkUpdateTasks`), and take it out with `null`. Its column does not change.

#### `GET /projects/{projectId}/drawers`

**List drawers in order**  
operationId: `listDrawers` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Drawer[]

#### `POST /projects/{projectId}/drawers`

**Add a drawer after the others**  
operationId: `createDrawer` · scope: `tasks:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `name` | body | string | yes | Up to 80 characters. |
| `startDate` | body | date |  |  |
| `endDate` | body | date |  | Not before `startDate`. |

Request example:
```json
{
  "name": "Sprint 3",
  "startDate": "2027-01-04",
  "endDate": "2027-01-17"
}
```

Returns: `201` Drawer

#### `GET /projects/{projectId}/drawers/{drawerId}`

**Get a drawer**  
operationId: `getDrawer` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `drawerId` | path | string | yes | ID |

Returns: `200` Drawer

#### `PATCH /projects/{projectId}/drawers/{drawerId}`

**Rename a drawer or change its dates**  
operationId: `updateDrawer` · scope: `tasks:write` · concurrency

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `drawerId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `name` | body | string |  |  |
| `startDate` | body | date | null |  |  |
| `endDate` | body | date | null |  |  |

Returns: `200` Drawer

#### `DELETE /projects/{projectId}/drawers/{drawerId}`

**Delete a drawer**  
operationId: `deleteDrawer` · scope: `tasks:write` · concurrency, dry-run

Its tasks are not deleted: they stay in the project, in no drawer.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `drawerId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `PUT /projects/{projectId}/drawers/order`

**Set the full drawer order**  
operationId: `reorderDrawers` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `drawerIds` | body | string[] | yes | All drawer ids in the new order. |

Returns: `200` Drawer[]

### Tasks

Cards on the board: CRUD, moving, bulk operations and history.

#### `GET /projects/{projectId}/tasks`

**List and filter tasks**  
operationId: `listTasks` · scope: `tasks:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `columnId` | query | string |  |  |
| `drawerId` | query | string |  | `drw_` id, or `none` for tasks in no drawer. |
| `assigneeId` | query | string |  | `mem_` id, `me` or `none`. |
| `priority` | query | string |  |  |
| `labelId` | query | string |  |  |
| `status` | query | string |  | `OPEN`, `DONE`, `ALL`. |
| `dueBefore` | query | date |  |  |
| `dueAfter` | query | date |  |  |
| `overdue` | query | boolean |  |  |
| `updatedSince` | query | datetime |  | For incremental sync. |
| `archived` | query | boolean |  |  |
| `q` | query | string |  | Full-text search in title, description and comments. |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Task[]

#### `POST /projects/{projectId}/tasks`

**Create a task**  
operationId: `createTask` · scope: `tasks:write` · idempotent, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `Idempotency-Key` | header | string |  | Recommended. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `title` | body | string | yes |  |
| `columnId` | body | string |  | Default: project default column. |
| `description` | body | string | null |  | Markdown. |
| `priority` | body | string |  | `LOW`, `MEDIUM`, `HIGH` or `CRITICAL`. Default `MEDIUM`. |
| `startDate` | body | date | null |  |  |
| `endDate` | body | date | null |  | Not before `startDate`. |
| `assigneeIds` | body | string[] |  | `mem_` ids. For now at most one; an empty list leaves it unassigned. |
| `labelIds` | body | string[] |  | Replaces the labels. |
| `drawerId` | body | string | null |  | `null` for no drawer. |
| `estimate` | body | number | null |  | In the unit of the project settings. |
| `position` | body | string | number |  | `top`, `bottom` or a fractional index. |
| `beforeTaskId` | body | string |  | Place before this task. |
| `afterTaskId` | body | string |  | Place after this task. |
| `customFields` | body | object |  | Values by field `key`. |
| `checklist` | body | string[] |  | Initial checklist items. |

Request example:
```json
{
  "title": "Fix login bug",
  "columnId": "col_todo",
  "priority": "HIGH",
  "endDate": "2026-12-22",
  "assigneeIds": [
    "mem_5"
  ],
  "labelIds": [
    "lbl_bug"
  ]
}
```

Returns: `201` Task

#### `GET /projects/{projectId}/tasks/{taskId}`

**Get a task (also by number: `/tasks/42`)**  
operationId: `getTask` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `expand` | query | string |  | `assignees,labels,checklist,comments,column` |

Returns: `200` Task

#### `PATCH /projects/{projectId}/tasks/{taskId}`

**Update any task field**  
operationId: `updateTask` · scope: `tasks:write` · concurrency, dry-run

Only the fields you send change. `null` clears a field.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `title` | body | string |  |  |
| `columnId` | body | string |  | Moves it to that column. |
| `description` | body | string | null |  | Markdown. |
| `priority` | body | string |  | `LOW`, `MEDIUM`, `HIGH` or `CRITICAL`. Default `MEDIUM`. |
| `startDate` | body | date | null |  |  |
| `endDate` | body | date | null |  | Not before `startDate`. |
| `assigneeIds` | body | string[] |  | `mem_` ids. For now at most one; an empty list leaves it unassigned. |
| `labelIds` | body | string[] |  | Replaces the labels. |
| `drawerId` | body | string | null |  | `null` for no drawer. |
| `estimate` | body | number | null |  | In the unit of the project settings. |
| `position` | body | string | number |  | `top`, `bottom` or a fractional index. |
| `beforeTaskId` | body | string |  | Place before this task. |
| `afterTaskId` | body | string |  | Place after this task. |
| `customFields` | body | object |  | Values by field `key`. |
| `archived` | body | boolean |  |  |

Request example:
```json
{
  "priority": "CRITICAL",
  "endDate": null
}
```

Returns: `200` Task

#### `DELETE /projects/{projectId}/tasks/{taskId}`

**Delete a task (goes to trash for 30 days)**  
operationId: `deleteTask` · scope: `tasks:write` · dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `POST /projects/{projectId}/tasks/{taskId}/move`

**Move to another column and/or position**  
operationId: `moveTask` · scope: `tasks:write` · concurrency

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `columnId` | body | string | yes |  |
| `position` | body | string | number |  | `top`, `bottom`, or fractional index. |
| `beforeTaskId` | body | string |  | Place before this task. |
| `afterTaskId` | body | string |  | Place after this task. |

Returns: `200` Task

#### `POST /projects/{projectId}/tasks/{taskId}/duplicate`

**Copy a task (optionally into another project)**  
operationId: `duplicateTask` · scope: `tasks:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `projectId` | body | string |  |  |
| `columnId` | body | string |  |  |

Returns: `201` Task

#### `POST /projects/{projectId}/tasks/{taskId}/archive`

**Archive a task**  
operationId: `archiveTask` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |

Returns: `200` Task

#### `POST /projects/{projectId}/tasks/{taskId}/restore`

**Restore from archive or trash**  
operationId: `restoreTask` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |

Returns: `200` Task

#### `GET /projects/{projectId}/tasks/{taskId}/history`

**Activity entries for this task**  
operationId: `getTaskHistory` · scope: `tasks:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` ActivityEntry[]

#### `POST /projects/{projectId}/tasks/bulk`

**Create up to 100 tasks at once**  
operationId: `bulkCreateTasks` · scope: `tasks:write` · bulk, idempotent, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `tasks` | body | object[] | yes | Same shape as createTask. |
| `atomic` | body | boolean |  | All or nothing. Default true. |

Returns: `200` `{ data: Task[], errors: [] }`

#### `PATCH /projects/{projectId}/tasks/bulk`

**Apply a patch to many tasks (by ids or filter)**  
operationId: `bulkUpdateTasks` · scope: `tasks:write` · bulk, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `ids` | body | string[] |  | Task ids. |
| `filter` | body | object |  | Same filters as listTasks. |
| `patch` | body | object | yes | Fields to set, incl. `columnId` and `drawerId`. |

Request example:
```json
{
  "filter": {
    "columnId": "col_done",
    "updatedBefore": "2026-11-01"
  },
  "patch": {
    "archived": true
  }
}
```

Returns: `200` `{ matched, updated, errors }`

#### `POST /projects/{projectId}/tasks/bulk-delete`

**Delete many tasks**  
operationId: `bulkDeleteTasks` · scope: `tasks:write` · bulk, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `ids` | body | string[] | yes |  |

Returns: `200`

#### `GET /projects/{projectId}/trash`

**Deleted tasks, events, elements and blackboards (30-day retention)**  
operationId: `listTrash` · scope: `tasks:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `type` | query | string |  | `TASK`, `EVENT`, `ELEMENT` or `BLACKBOARD`. |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200`

#### `POST /projects/{projectId}/trash/{trashId}/restore`

**Restore a deleted task, event, element or blackboard (gets a new id; `restoredFromId` links the old one)**  
operationId: `restoreFromTrash` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `trashId` | path | string | yes | ID |

Returns: `201`

#### `DELETE /projects/{projectId}/trash/{trashId}`

**Delete a trash item for good**  
operationId: `purgeTrashItem` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `trashId` | path | string | yes | ID |

Returns: `204`

### Task details

Labels, comments, checklists, attachments, dependencies and watchers.

#### `GET /projects/{projectId}/labels`

**Project labels**  
operationId: `listLabels` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Label[]

#### `POST /projects/{projectId}/labels`

**Create a label**  
operationId: `createLabel` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `name` | body | string | yes |  |
| `color` | body | string | yes |  |

Returns: `201` Label

#### `PATCH /projects/{projectId}/labels/{labelId}`

**Edit a label**  
operationId: `updateLabel` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `labelId` | path | string | yes | ID |
| `name` | body | string |  |  |
| `color` | body | string |  | Like `#3b82f6`. |

Returns: `200` Label

#### `DELETE /projects/{projectId}/labels/{labelId}`

**Delete a label (removed from tasks)**  
operationId: `deleteLabel` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `labelId` | path | string | yes | ID |

Returns: `204`

#### `PUT /projects/{projectId}/tasks/{taskId}/labels`

**Replace the labels of a task**  
operationId: `setTaskLabels` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `labelIds` | body | string[] | yes |  |

Returns: `200` Task

#### `GET /projects/{projectId}/tasks/{taskId}/comments`

**Comments of a task**  
operationId: `listComments` · scope: `tasks:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Comment[]

#### `POST /projects/{projectId}/tasks/{taskId}/comments`

**Add a comment (Markdown, `@username` mentions notify)**  
operationId: `createComment` · scope: `tasks:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `body` | body | string | yes |  |
| `parentId` | body | string |  | Reply to a comment. |

Returns: `201` Comment

#### `PATCH /projects/{projectId}/tasks/{taskId}/comments/{commentId}`

**Edit your comment**  
operationId: `updateComment` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `commentId` | path | string | yes | ID |
| `body` | body | string | yes | Markdown. |

Returns: `200` Comment

#### `DELETE /projects/{projectId}/tasks/{taskId}/comments/{commentId}`

**Delete a comment**  
operationId: `deleteComment` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `commentId` | path | string | yes | ID |

Returns: `204`

#### `PUT /projects/{projectId}/tasks/{taskId}/comments/{commentId}/reactions/{emoji}`

**Add your reaction**  
operationId: `reactToComment` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `commentId` | path | string | yes | ID |
| `emoji` | path | string | yes | ID |

Returns: `204`

#### `DELETE /projects/{projectId}/tasks/{taskId}/comments/{commentId}/reactions/{emoji}`

**Remove your reaction**  
operationId: `unreactToComment` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `commentId` | path | string | yes | ID |
| `emoji` | path | string | yes | ID |

Returns: `204`

#### `GET /projects/{projectId}/tasks/{taskId}/checklist`

**Checklist items**  
operationId: `listChecklist` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |

Returns: `200` ChecklistItem[]

#### `POST /projects/{projectId}/tasks/{taskId}/checklist`

**Add a checklist item**  
operationId: `createChecklistItem` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `text` | body | string | yes |  |
| `position` | body | integer |  |  |

Returns: `201` ChecklistItem

#### `PATCH /projects/{projectId}/tasks/{taskId}/checklist/{itemId}`

**Edit, tick or reorder an item**  
operationId: `updateChecklistItem` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `itemId` | path | string | yes | ID |
| `text` | body | string |  |  |
| `done` | body | boolean |  |  |
| `position` | body | integer |  |  |
| `assigneeId` | body | string | null |  | `mem_` id. |

Returns: `200` ChecklistItem

#### `DELETE /projects/{projectId}/tasks/{taskId}/checklist/{itemId}`

**Delete an item**  
operationId: `deleteChecklistItem` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `itemId` | path | string | yes | ID |

Returns: `204`

#### `GET /projects/{projectId}/tasks/{taskId}/attachments`

**Files and links attached to a task**  
operationId: `listTaskAttachments` · scope: `tasks:read`

Each has `type` (`FILE` or `LINK`), `url`, `name`, `file` and who added it: `addedById`, a user, or `addedByMemberId` when it came in an import under a temporary name.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |

Returns: `200`

#### `POST /projects/{projectId}/tasks/{taskId}/attachments`

**Attach an uploaded file or a URL**  
operationId: `attachToTask` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `fileId` | body | string |  |  |
| `url` | body | string |  |  |

Returns: `201`

#### `DELETE /projects/{projectId}/tasks/{taskId}/attachments/{attachmentId}`

**Remove an attachment**  
operationId: `detachFromTask` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `attachmentId` | path | string | yes | ID |

Returns: `204`

#### `GET /projects/{projectId}/tasks/{taskId}/dependencies`

**Tasks blocking / blocked by this task**  
operationId: `listDependencies` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |

Returns: `200`

#### `POST /projects/{projectId}/tasks/{taskId}/dependencies`

**Mark this task as blocked by another (cycles rejected)**  
operationId: `addDependency` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `blockedByTaskId` | body | string | yes |  |

Returns: `201`

#### `DELETE /projects/{projectId}/tasks/{taskId}/dependencies/{blockedByTaskId}`

**Remove a dependency**  
operationId: `removeDependency` · scope: `tasks:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |
| `blockedByTaskId` | path | string | yes | ID |

Returns: `204`

#### `PUT /projects/{projectId}/tasks/{taskId}/watchers/me`

**Get notified about changes to a task**  
operationId: `watchTask` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |

Returns: `204`

#### `DELETE /projects/{projectId}/tasks/{taskId}/watchers/me`

**Stop watching**  
operationId: `unwatchTask` · scope: `tasks:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `taskId` | path | string | yes | ID |

Returns: `204`

### Calendar & events

Project calendar: events plus tasks with dates.

#### `GET /projects/{projectId}/calendar`

**Merged view of events and dated tasks in a range**  
operationId: `getCalendar` · scope: `events:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `from` | query | date | yes |  |
| `to` | query | date | yes |  |
| `include` | query | string |  | `events,tasks`. Default both. |

Returns: `200`

#### `GET /projects/{projectId}/events`

**List events**  
operationId: `listEvents` · scope: `events:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `from` | query | datetime |  |  |
| `to` | query | datetime |  |  |
| `type` | query | string |  |  |
| `attendeeId` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Event[]

#### `POST /projects/{projectId}/events`

**Create an event**  
operationId: `createEvent` · scope: `events:write` · idempotent, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `title` | body | string | yes |  |
| `startsAt` | body | datetime | yes |  |
| `type` | body | string |  | `MEETING`, `MILESTONE`, `DEADLINE`, `REMINDER` or `OTHER`. Default `MEETING`. |
| `endsAt` | body | datetime | null |  | Not before `startsAt`. |
| `allDay` | body | boolean |  |  |
| `description` | body | string | null |  |  |
| `location` | body | string | null |  |  |
| `recurrence` | body | string | null |  | RRULE. |
| `attendeeIds` | body | string[] |  | `mem_` ids. Replaces the list. |
| `linkedTaskIds` | body | string[] |  | Replaces the list. |

Request example:
```json
{
  "title": "Sprint review",
  "startsAt": "2026-12-23T10:00:00Z",
  "endsAt": "2026-12-23T11:00:00Z",
  "recurrence": "FREQ=WEEKLY;BYDAY=WE"
}
```

Returns: `201` Event

#### `GET /projects/{projectId}/events/{eventId}`

**Get an event**  
operationId: `getEvent` · scope: `events:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `eventId` | path | string | yes | ID |
| `expand` | query | string |  | `rsvps`. |

Returns: `200` Event

#### `PATCH /projects/{projectId}/events/{eventId}`

**Update an event (`scope=this|following|all` for recurring)**  
operationId: `updateEvent` · scope: `events:write` · concurrency, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `eventId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `scope` | query | string |  | For recurring events: `this`, `following` or `all` (default). |
| `occurrenceDate` | query | date |  | Which occurrence. Required with `this` and `following`. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |
| `title` | body | string |  |  |
| `startsAt` | body | datetime |  |  |
| `type` | body | string |  | `MEETING`, `MILESTONE`, `DEADLINE`, `REMINDER` or `OTHER`. Default `MEETING`. |
| `endsAt` | body | datetime | null |  | Not before `startsAt`. |
| `allDay` | body | boolean |  |  |
| `description` | body | string | null |  |  |
| `location` | body | string | null |  |  |
| `recurrence` | body | string | null |  | RRULE. |
| `attendeeIds` | body | string[] |  | `mem_` ids. Replaces the list. |
| `linkedTaskIds` | body | string[] |  | Replaces the list. |

Returns: `200` Event

#### `DELETE /projects/{projectId}/events/{eventId}`

**Delete an event**  
operationId: `deleteEvent` · scope: `events:write` · concurrency, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `eventId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `scope` | query | string |  | For recurring events: `this`, `following` or `all` (default). |
| `occurrenceDate` | query | date |  | Which occurrence. Required with `this` and `following`. |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `POST /projects/{projectId}/events/{eventId}/rsvp`

**Accept / decline / tentative**  
operationId: `respondToEvent` · scope: `events:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `eventId` | path | string | yes | ID |
| `response` | body | string | yes | `ACCEPTED`, `DECLINED`, `TENTATIVE`. |

Returns: `200`

#### `GET /projects/{projectId}/calendar.ics`

**Subscribable iCalendar feed (token in query for calendar apps)**  
operationId: `getIcsFeed` · scope: `events:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `token` | query | string |  | Feed token from `POST /me/calendar-feeds`. |

Returns: `200`

#### `POST /me/calendar-feeds`

**Create a private ICS feed URL (one project or all)**  
operationId: `createCalendarFeed` · scope: `events:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectIds` | body | string[] |  |  |

Returns: `201`

#### `DELETE /me/calendar-feeds/{feedId}`

**Revoke an ICS feed token**  
operationId: `deleteCalendarFeed` · scope: `events:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `feedId` | path | string | yes | ID |

Returns: `204`

### Blackboards

Grid canvases with notes, images, PDFs, links and references. A project has one or more; one of them is the main one, which cannot be deleted. A blackboard can be placed on another as an element. Paths under `/blackboard` (without an id) act on the main blackboard.

#### `GET /projects/{projectId}/blackboards`

**List the blackboards of a project in their chosen order (`sort=name` for alphabetical)**  
operationId: `listBlackboards` · scope: `blackboard:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Blackboard[]

#### `POST /projects/{projectId}/blackboards`

**Create a blackboard**  
operationId: `createBlackboard` · scope: `blackboard:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `name` | body | string |  | Up to 80 characters. Numbered automatically when omitted. |
| `main` | body | boolean |  | Make it the main blackboard. Default false. |

Returns: `201` Blackboard

#### `PUT /projects/{projectId}/blackboards/order`

**Set the full order of the blackboards**  
operationId: `reorderBlackboards` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardIds` | body | string[] | yes | All blackboard ids in the new order. |

Returns: `200` Blackboard[]

#### `PUT /projects/{projectId}/blackboards/{blackboardId}/shelf/order`

**Set the full order of the staged elements of a blackboard**  
operationId: `reorderShelf` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |
| `elementIds` | body | string[] | yes | All staged element ids in the new order. |

Returns: `200` BlackboardElement[]

#### `GET /projects/{projectId}/blackboards/{blackboardId}`

**One blackboard with all its elements**  
operationId: `getBlackboardById` · scope: `blackboard:read`

Blackboards placed on it appear as elements with a `reference`; their contents are never embedded. Follow the ids to go deeper.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |

Returns: `200` Blackboard + elements

#### `PATCH /projects/{projectId}/blackboards/{blackboardId}`

**Rename a blackboard or make it the main one**  
operationId: `updateBlackboard` · scope: `blackboard:write` · concurrency

To change the main blackboard, send `main: true` on the new one. `main: false` on the main blackboard returns 422.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `name` | body | string |  | Up to 80 characters. |
| `main` | body | boolean |  | Only `true` changes anything. |

Returns: `200` Blackboard

#### `DELETE /projects/{projectId}/blackboards/{blackboardId}`

**Delete a blackboard and its elements (goes to trash for 30 days)**  
operationId: `deleteBlackboard` · scope: `blackboard:write` · dry-run

Allowed for its creator, the group leader and members with `PROJECT_EDIT`. It also disappears from the blackboards that show it. The main blackboard returns 409 `main_blackboard`.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |
| `dryRun` | query | boolean |  | Validate and return the would-be result without persisting. |

Returns: `204`

#### `GET /projects/{projectId}/blackboards/{blackboardId}/preview`

**Small version of a blackboard, enough to draw a miniature**  
operationId: `getBlackboardPreview` · scope: `blackboard:read`

Blackboards inside it are plain tiles without contents, so blackboards that contain each other never recurse.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |

Returns: `200`

#### `POST /projects/{projectId}/blackboards/{blackboardId}/resize`

**Add or remove rows/columns at an edge**  
operationId: `resizeBlackboardById` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |
| `edge` | body | string | yes | `TOP`, `BOTTOM`, `LEFT`, `RIGHT`. |
| `delta` | body | integer | yes | +n adds, -n removes (only empty lines). |

Returns: `200` Blackboard

#### `POST /projects/{projectId}/blackboards/{blackboardId}/shrink-to-fit`

**Trim empty rows and columns**  
operationId: `shrinkBlackboardById` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |

Returns: `200` Blackboard

#### `GET /projects/{projectId}/blackboards/{blackboardId}/elements`

**List the elements of a blackboard**  
operationId: `listBlackboardElements` · scope: `blackboard:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |
| `staged` | query | boolean |  | Only unplaced elements. |
| `attachmentType` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` BlackboardElement[]

#### `POST /projects/{projectId}/blackboards/{blackboardId}/elements`

**Create an element (text, image, PDF, link, task/event reference, or another blackboard)**  
operationId: `createBlackboardElement` · scope: `blackboard:write` · idempotent

To place a blackboard, send `attachmentType: "BLACKBOARD_REFERENCE"` and `reference: { "type": "BLACKBOARD", "id": "bb_..." }`. A blackboard cannot be placed on itself (422 `self_reference`), but two blackboards may contain each other.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `blackboardId` | path | string | yes | ID |
| `type` | body | string | yes |  |
| `attachmentType` | body | string |  |  |
| `row` | body | integer |  | Omit to stage. |
| `col` | body | integer |  |  |
| `width` | body | integer |  | Default 1. |
| `height` | body | integer |  | Default 1. |
| `text` | body | string |  |  |
| `fileId` | body | string |  | For IMAGE / PDF. |
| `url` | body | string |  | For LINK. |
| `reference` | body | object |  | `{ type, id }` for task, event and blackboard references. |

Returns: `201` BlackboardElement

#### `GET /projects/{projectId}/blackboard`

**The main blackboard with all its elements**  
operationId: `getBlackboard` · scope: `blackboard:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Blackboard + elements

#### `POST /projects/{projectId}/blackboard/resize`

**Add or remove rows/columns of the main blackboard**  
operationId: `resizeBlackboard` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `edge` | body | string | yes | `TOP`, `BOTTOM`, `LEFT`, `RIGHT`. |
| `delta` | body | integer | yes | +n adds, -n removes (only empty lines). |

Returns: `200` Blackboard

#### `POST /projects/{projectId}/blackboard/shrink-to-fit`

**Trim empty rows and columns of the main blackboard**  
operationId: `shrinkBlackboard` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200` Blackboard

#### `GET /projects/{projectId}/blackboard/elements`

**List the elements of the main blackboard**  
operationId: `listElements` · scope: `blackboard:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `staged` | query | boolean |  | Only unplaced elements. |
| `attachmentType` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` BlackboardElement[]

#### `POST /projects/{projectId}/blackboard/elements`

**Create an element on the main blackboard**  
operationId: `createElement` · scope: `blackboard:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `type` | body | string | yes |  |
| `attachmentType` | body | string |  |  |
| `row` | body | integer |  | Omit to stage. |
| `col` | body | integer |  |  |
| `width` | body | integer |  | Default 1. |
| `height` | body | integer |  | Default 1. |
| `text` | body | string |  |  |
| `fileId` | body | string |  | For IMAGE / PDF. |
| `url` | body | string |  | For LINK. |
| `reference` | body | object |  | `{ type, id }` for task, event and blackboard references. |

Returns: `201` BlackboardElement

#### `GET /projects/{projectId}/blackboard/elements/{elementId}`

**Get an element of any blackboard**  
operationId: `getElement` · scope: `blackboard:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `elementId` | path | string | yes | ID |

Returns: `200` BlackboardElement

#### `PATCH /projects/{projectId}/blackboard/elements/{elementId}`

**Edit content, geometry, link or reference of an element of any blackboard**  
operationId: `updateElement` · scope: `blackboard:write` · concurrency

Geometry changes that would overlap other elements return 409.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `elementId` | path | string | yes | ID |
| `If-Match` | header | string |  | Current `version` (ETag) of the object. Mismatch returns 412. |
| `text` | body | string | null |  |  |
| `fileId` | body | string |  | Another image or PDF, for those elements. |
| `url` | body | string |  | For link and image elements. |
| `reference` | body | object |  | `{ type, id }`, for reference elements. |
| `row` | body | integer |  | Always with `col`. |
| `col` | body | integer |  |  |
| `width` | body | integer |  | In cells. |
| `height` | body | integer |  | In cells. |

Returns: `200` BlackboardElement

#### `POST /projects/{projectId}/blackboard/elements/{elementId}/unstage`

**Remove from the grid but keep it in the tray**  
operationId: `unstageElement` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `elementId` | path | string | yes | ID |

Returns: `200` BlackboardElement

#### `DELETE /projects/{projectId}/blackboard/elements/{elementId}`

**Delete an element**  
operationId: `deleteElement` · scope: `blackboard:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `elementId` | path | string | yes | ID |

Returns: `204`

#### `GET /link-preview`

**Fetch title, description and image for a URL**  
operationId: `getLinkPreview` · scope: `blackboard:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `url` | query | string | yes |  |

Returns: `200`

### Project themes

Themes change how the web app looks inside a project, for everyone in it. Every upload is kept, so the list is also the history to go back to. The "Themes" guide explains how to make one.

#### `GET /projects/{projectId}/themes`

**Every theme uploaded to the project, newest first**  
operationId: `listThemes` · scope: `projects:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Theme[]

#### `POST /projects/{projectId}/themes`

**Upload a theme**  
operationId: `createTheme` · scope: `projects:write` · idempotent

As multipart with `file` (a .zip, or a single .css) and optional `name`, `description` and `activate`, or as JSON with the files written out. It becomes the active theme unless `activate` is false. Needs the `THEME_MANAGE` permission. A problem in the theme returns 422 saying which file and line.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `files` | body | object[] |  | `{ path, content, encoding }`, with `encoding` `UTF8` (default) or `BASE64`. |
| `fileId` | body | string |  | Alternatively, a .zip or .css uploaded with `createUpload` or `/files`. |
| `name` | body | string |  | Default: the one in theme.json. |
| `description` | body | string |  |  |
| `activate` | body | boolean |  | Default true. |

Request example:
```json
{
  "files": [
    {
      "path": "theme.json",
      "content": "{ \"name\": \"Halloween\", \"mode\": \"dark\" }"
    },
    {
      "path": "theme.css",
      "content": ":root { --background: 24 60% 6%; } [data-part='column'] { border-color: orange; }"
    }
  ]
}
```

Returns: `201` Theme (with its files)

#### `GET /projects/{projectId}/themes/{themeId}`

**A theme and the list of its files**  
operationId: `getTheme` · scope: `projects:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `themeId` | path | string | yes | ID |

Returns: `200` Theme (with its files)

#### `GET /projects/{projectId}/themes/{themeId}/file`

**Read one file of a theme**  
operationId: `getThemeFile` · scope: `projects:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `themeId` | path | string | yes | ID |
| `path` | query | string | yes | Path in the theme, e.g. `theme.css`. |

Returns: `200`
```json
{
  "path": "theme.css",
  "mimeType": "text/css",
  "encoding": "UTF8",
  "content": ":root { ... }"
}
```

#### `PATCH /projects/{projectId}/themes/{themeId}`

**Change the name or description**  
operationId: `updateTheme` · scope: `projects:write`

The files of a theme never change. To change them, upload it again.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `themeId` | path | string | yes | ID |
| `name` | body | string |  |  |
| `description` | body | string | null |  |  |

Returns: `200` Theme

#### `DELETE /projects/{projectId}/themes/{themeId}`

**Delete a theme from the history**  
operationId: `deleteTheme` · scope: `projects:write`

Only who uploaded it, the leader, or members with `PROJECT_EDIT`. If it was active, the project goes back to the normal look.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `themeId` | path | string | yes | ID |

Returns: `204`

#### `GET /projects/{projectId}/themes/{themeId}/download`

**Download the .zip of a theme**  
operationId: `downloadTheme` · scope: `projects:read`

Without a token, use the `downloadUrl` that `getTheme` returns.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `themeId` | path | string | yes | ID |
| `expires` | query | string |  | From `downloadUrl`. |
| `token` | query | string |  | From `downloadUrl`. |

Returns: `200`

#### `GET /projects/{projectId}/themes/{themeId}/content`

**What the web app loads to show a theme: checked CSS and all the files in Base64**  
operationId: `getThemeContent` · scope: `projects:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `themeId` | path | string | yes | ID |

Returns: `200`

#### `GET /projects/{projectId}/theme`

**The theme the project shows now**  
operationId: `getActiveTheme` · scope: `projects:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |

Returns: `200`
```json
{
  "activeThemeId": null,
  "theme": null
}
```

#### `PUT /projects/{projectId}/theme`

**Choose the theme the project shows to everyone**  
operationId: `setActiveTheme` · scope: `projects:write`

Open boards change at once. Members who turned themes off in their browser keep the normal look.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `themeId` | body | string | null | yes | `null` for the normal look. |

Returns: `200`

### Files

Upload once, reference everywhere by `fileId`.

#### `POST /files/uploads`

**Get a one-time address to upload a file to**  
operationId: `createUpload` · scope: `files:write` · idempotent

For when the call itself cannot carry the file, as with MCP tools. Send the bytes as the body of a `PUT` to `uploadUrl`, without an Authorization header: `curl -T theme.zip "<uploadUrl>"`. The answer is the File, whose `id` is the `fileId` that other operations take. The address works once, for 15 minutes; anyone who has it can use it, so do not share it.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `name` | body | string | yes | File name, with its extension. |
| `mimeType` | body | string |  | Default: the usual one for the extension. |
| `projectId` | body | string |  | Owner project (controls access). Without it, only you can read the file. |
| `forImport` | body | boolean |  | For `importProject`: up to 95 MB instead of 20, and deleted after 24 hours. Default false. |

Request example:
```json
{
  "name": "halloween.zip"
}
```

Returns: `201`
```json
{
  "uploadUrl": "https://<your-host>/api/v1/files/uploads/3f9c...",
  "method": "PUT",
  "maxBytes": 20971520,
  "expiresAt": "2026-12-24T12:15:00Z",
  "example": "curl -T <path of the file> 'https://<your-host>/api/v1/files/uploads/3f9c...'"
}
```

#### `PUT /files/uploads/{token}`

**Upload the file to an address from `createUpload`**  
operationId: `uploadToLink` · scope: `public`

The body is the file itself. `403 invalid_upload_link` if the address expired or was used.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `token` | path | string | yes | ID |

Returns: `201` File

#### `POST /files`

**Upload a file (multipart `file`, or JSON with its `url` or `content`)**  
operationId: `uploadFile` · scope: `files:write` · idempotent

Up to 20 MB. `content` is meant for small files; for the rest use a form or `createUpload`.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `url` | body | string |  | Public address to fetch it from. |
| `content` | body | string |  | Or the file itself, in Base64. |
| `name` | body | string |  | File name. Required with `content`. |
| `mimeType` | body | string |  | Default: the usual one for the extension. |
| `projectId` | body | string |  | Owner project (controls access). |

Returns: `201` File

#### `POST /files/import`

**Upload a big file to import (up to 95 MB)**  
operationId: `uploadImportFile` · scope: `files:write`

The request body is the file itself, not a form: `curl --data-binary @project.json -H "Content-Type: application/octet-stream"`. Only you can read it, and it is deleted after 24 hours. Of these and your exports, the newest 5 are kept.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `name` | query | string |  | File name. Default `project.json`. |

Returns: `201` File

#### `GET /files/{fileId}`

**File metadata and signed download URL**  
operationId: `getFile` · scope: `files:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `fileId` | path | string | yes | ID |

Returns: `200` File

#### `GET /files/{fileId}/content`

**Download the bytes**  
operationId: `downloadFile` · scope: `files:read`

Without a token, use the `url` that `getFile` returns.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `fileId` | path | string | yes | ID |
| `expires` | query | string |  | From `url`. |
| `token` | query | string |  | From `url`. |

Returns: `200`

#### `DELETE /files/{fileId}`

**Delete a file and detach it everywhere**  
operationId: `deleteFile` · scope: `files:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `fileId` | path | string | yes | ID |

Returns: `204`

#### `GET /projects/{projectId}/files`

**All files in a project**  
operationId: `listProjectFiles` · scope: `files:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `mimeType` | query | string |  | Prefix match, e.g. `image/`. |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` File[]

### Notifications & announcements

Your inbox and project-wide announcements.

#### `GET /me/notifications`

**Your inbox**  
operationId: `listNotifications` · scope: `notifications:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `unread` | query | boolean |  |  |
| `kind` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Notification[]

#### `PATCH /me/notifications/{notificationId}`

**Mark read / unread**  
operationId: `markNotification` · scope: `notifications:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `notificationId` | path | string | yes | ID |
| `read` | body | boolean | yes |  |

Returns: `200`

#### `POST /me/notifications/mark-all-read`

**Mark everything read (optionally per project)**  
operationId: `markAllNotificationsRead` · scope: `notifications:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | body | string |  |  |

Returns: `204`

#### `GET /projects/{projectId}/announcements`

**Announcements of a project**  
operationId: `listAnnouncements` · scope: `notifications:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200`

#### `POST /projects/{projectId}/announcements`

**Send an announcement to roles or members**  
operationId: `createAnnouncement` · scope: `notifications:write` · idempotent

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `text` | body | string | yes |  |
| `roleIds` | body | string[] |  | Recipients by role. Default all. |
| `memberIds` | body | string[] |  |  |
| `channels` | body | string[] |  | `IN_APP`, `EMAIL`. |

Returns: `201`

#### `DELETE /projects/{projectId}/announcements/{announcementId}`

**Delete an announcement**  
operationId: `deleteAnnouncement` · scope: `notifications:write`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `announcementId` | path | string | yes | ID |

Returns: `204`

### Activity log

Immutable audit trail of every change, from the web app, the API or agents.

#### `GET /projects/{projectId}/activity`

**Activity of a project**  
operationId: `listProjectActivity` · scope: `activity:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projectId` | path | string | yes | ID |
| `event` | query | string |  | Pattern, e.g. `task.*`. |
| `actorUserId` | query | string |  |  |
| `apiKeyId` | query | string |  |  |
| `source` | query | string |  | `WEB`, `API`, `MCP`, ... |
| `subjectId` | query | string |  | Any object id. |
| `from` | query | datetime |  |  |
| `to` | query | datetime |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` ActivityEntry[]

#### `GET /workgroups/{workGroupId}/activity`

**Activity across a working group (leader)**  
operationId: `listWorkGroupActivity` · scope: `activity:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `workGroupId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` ActivityEntry[]

#### `GET /me/activity`

**Everything you (and your keys) did**  
operationId: `listMyActivity` · scope: `activity:read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` ActivityEntry[]

#### `GET /activity/{activityId}`

**One entry with full diff**  
operationId: `getActivityEntry` · scope: `activity:read`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `activityId` | path | string | yes | ID |

Returns: `200` ActivityEntry

#### `GET /webhooks/event-types`

**All event types (`project.created`, `task.moved`, `member.added`, ...)**  
operationId: `listEventTypes` · scope: `public`

Returns: `200`

### Search

One search box over everything you can see.

#### `GET /search`

**Full-text search across groups, projects, tasks, comments, events and blackboard notes**  
operationId: `search` · scope: `read` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `q` | query | string | yes |  |
| `types` | query | string |  | e.g. `task,comment`. |
| `projectId` | query | string |  |  |
| `workGroupId` | query | string |  |  |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200`
```json
{
  "data": [
    {
      "type": "TASK",
      "id": "tsk_88",
      "projectId": "prj_7Hq2",
      "title": "#42 Fix login bug",
      "highlight": "Google sign-in <em>loops</em>"
    }
  ],
  "hasMore": false
}
```

### Webhooks

Push events to your own HTTPS endpoints.

#### `GET /webhooks`

**Your webhooks**  
operationId: `listWebhooks` · scope: `webhooks:manage` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200` Webhook[]

#### `POST /webhooks`

**Register an endpoint**  
operationId: `createWebhook` · scope: `webhooks:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `url` | body | string | yes |  |
| `events` | body | string[] | yes |  |
| `projectIds` | body | string[] |  |  |
| `description` | body | string |  |  |

Returns: `201` Webhook (with secret)

#### `GET /webhooks/{webhookId}`

**Get a webhook**  
operationId: `getWebhook` · scope: `webhooks:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `webhookId` | path | string | yes | ID |

Returns: `200` Webhook

#### `PATCH /webhooks/{webhookId}`

**Change URL, events, filters or pause it**  
operationId: `updateWebhook` · scope: `webhooks:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `webhookId` | path | string | yes | ID |
| `url` | body | string |  |  |
| `events` | body | string[] |  | Replaces them. |
| `projectIds` | body | string[] |  | `null` for all. |
| `description` | body | string | null |  |  |
| `active` | body | boolean |  | `false` pauses it. |

Returns: `200` Webhook

#### `DELETE /webhooks/{webhookId}`

**Delete a webhook**  
operationId: `deleteWebhook` · scope: `webhooks:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `webhookId` | path | string | yes | ID |

Returns: `204`

#### `POST /webhooks/{webhookId}/rotate-secret`

**New signing secret**  
operationId: `rotateWebhookSecret` · scope: `webhooks:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `webhookId` | path | string | yes | ID |

Returns: `200`

#### `POST /webhooks/{webhookId}/ping`

**Send a test `ping` event**  
operationId: `pingWebhook` · scope: `webhooks:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `webhookId` | path | string | yes | ID |

Returns: `200`

#### `GET /webhooks/{webhookId}/deliveries`

**Recent deliveries with status and response**  
operationId: `listDeliveries` · scope: `webhooks:manage` · paginated

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `webhookId` | path | string | yes | ID |
| `limit` | query | integer |  | Page size, 1-200. Default 50. |
| `cursor` | query | string |  | Opaque cursor from the previous page (`nextCursor`). |
| `sort` | query | string |  | Sort field, prefix with `-` for descending. e.g. `-updatedAt`. |
| `fields` | query | string |  | Comma-separated sparse fieldset, e.g. `id,title,priority`. |
| `expand` | query | string |  | Comma-separated relations to inline, e.g. `assignee,column`. |

Returns: `200`

#### `POST /webhooks/{webhookId}/deliveries/{deliveryId}/redeliver`

**Retry a delivery**  
operationId: `redeliver` · scope: `webhooks:manage`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `webhookId` | path | string | yes | ID |
| `deliveryId` | path | string | yes | ID |

Returns: `202`

### Realtime, batch & jobs

Streaming changes, combining calls and tracking long-running work.

#### `GET /stream`

**Server-Sent Events stream of activity**  
operationId: `streamEvents` · scope: `activity:read`

Response is `text/event-stream`. Each message: `id: act_..`, `event: task.moved`, `data: <ActivityEntry JSON>`. A `heartbeat` comment is sent every 25 s.

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `projects` | query | string |  | Comma-separated project ids. |
| `events` | query | string |  | Patterns. |
| `Last-Event-ID` | header | string |  | Resume after this event. |

Returns: `200`

#### `POST /batch`

**Run up to 50 operations in one request**  
operationId: `batch` · scope: `any` · bulk, idempotent, dry-run

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `atomic` | body | boolean |  | Roll everything back if one fails. Default false. |
| `operations` | body | object[] | yes | `{ id, method, path, body }`. Later ops can reference earlier results with `$ref:<id>.field`. |

Request example:
```json
{
  "atomic": true,
  "operations": [
    {
      "id": "col",
      "method": "POST",
      "path": "/projects/prj_7Hq2/columns",
      "body": {
        "name": "QA"
      }
    },
    {
      "id": "t1",
      "method": "POST",
      "path": "/projects/prj_7Hq2/tasks",
      "body": {
        "title": "Test checkout",
        "columnId": "$ref:col.id"
      }
    }
  ]
}
```

Returns: `200`
```json
{
  "results": [
    {
      "id": "col",
      "status": 201,
      "body": {
        "id": "col_qa"
      }
    },
    {
      "id": "t1",
      "status": 201,
      "body": {
        "id": "tsk_90"
      }
    }
  ]
}
```

#### `GET /jobs/{jobId}`

**Status and result of an async job**  
operationId: `getJob` · scope: `any`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `jobId` | path | string | yes | ID |

Returns: `200` Job

#### `POST /jobs/{jobId}/cancel`

**Cancel a queued or running job**  
operationId: `cancelJob` · scope: `any`

| Name | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `jobId` | path | string | yes | ID |

Returns: `200` Job

