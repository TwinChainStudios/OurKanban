import type { Guide } from './types.ts'

export const guides: Guide[] = [
  {
    id: 'introduction',
    title: 'Introduction',
    blocks: [
      {
        p: 'The OurKanban API gives you programmatic, full-power access to everything you can do in the web app: working groups, projects, columns, drawers, tasks, calendar events, blackboards, members, roles, files, notifications and the activity log. Anything a person can do by clicking, a script or an AI agent can do through the API.',
      },
      {
        p: 'It is a resource-oriented JSON-over-HTTPS API with predictable URLs, standard HTTP verbs and status codes, cursor pagination, webhooks and a realtime event stream. It is designed to be equally comfortable for humans writing integrations and for LLM agents that discover and call tools on their own.',
      },
      {
        table: {
          head: ['Property', 'Value'],
          rows: [
            ['Base URL', '`https://<your-host>/api/v1`'],
            ['Format', 'JSON (`application/json`), UTF-8, camelCase keys'],
            ['Auth', 'API key or OAuth access token in `Authorization: Bearer ...`'],
            ['Machine-readable spec', '`GET /api/v1/openapi.json` (OpenAPI 3.1) and the Markdown / OpenAPI export on this page'],
            ['Status', 'Available. All `/api/v1` endpoints are served. Create an API key in Account settings → API keys (or with `POST /api-keys`). Uploads are limited to 20 MB, or 95 MB for projects to import.'],
          ],
        },
      },
    ],
  },
  {
    id: 'quickstart',
    title: 'Quickstart',
    blocks: [
      { p: '1. Create an API key in Account settings > API keys (or with `POST /api-keys`). Copy it: the secret is only shown once.' },
      { p: '2. Call the API with the key as a bearer token:' },
      {
        lang: 'bash',
        code: `curl https://<your-host>/api/v1/me \\
  -H "Authorization: Bearer okb_live_3f9c..."`,
      },
      { p: '3. List your projects, then create a task in the first column:' },
      {
        lang: 'bash',
        code: `curl https://<your-host>/api/v1/projects?limit=5 -H "Authorization: Bearer $OKB_KEY"

curl -X POST https://<your-host>/api/v1/projects/prj_7Hq2/tasks \\
  -H "Authorization: Bearer $OKB_KEY" \\
  -H "Content-Type: application/json" \\
  -H "Idempotency-Key: 5d1c7a0e-create-login-bug" \\
  -d '{"title":"Fix login bug","columnId":"col_9aB1","priority":"HIGH"}'`,
      },
    ],
  },
  {
    id: 'authentication',
    title: 'Authentication & scopes',
    blocks: [
      {
        p: 'Every request (except endpoints marked public) needs `Authorization: Bearer <token>`. Three kinds of token are accepted:',
      },
      {
        list: [
          '**Personal API keys** (`okb_live_...`, `okb_test_...`): long-lived, created by a user, limited to the scopes and projects chosen at creation. Best for scripts, CI and agents.',
          '**OAuth 2.1 access tokens** (authorization code + PKCE): for third-party apps acting on behalf of a user who approved a consent screen. Valid for 1 hour, refreshable. See "Connecting apps with OAuth".',
          '**Session JWTs**: what the web app itself uses. Accepted so the web client and the public API are the same API, but not meant for integrations.',
        ],
      },
      {
        p: 'A key never has more power than the user who owns it: the effective permission of a call is the intersection of the key scopes, the key project restrictions and the user role permissions inside the project.',
      },
      {
        table: {
          head: ['Scope', 'Grants'],
          rows: [
            ['`profile:read` / `profile:write`', 'Your own user profile, preferences and avatar'],
            ['`workgroups:read` / `workgroups:write`', 'Working groups, their members and invitations'],
            ['`projects:read` / `projects:write`', 'Projects, settings, themes, templates, export/import, and the arrangement of your personal space'],
            ['`members:read` / `members:write`', 'Project members, roles and permissions'],
            ['`tasks:read` / `tasks:write`', 'Columns, drawers, tasks, labels, comments, checklists, dependencies'],
            ['`events:read` / `events:write`', 'Calendar events and calendar feeds'],
            ['`blackboard:read` / `blackboard:write`', 'Blackboards and their elements'],
            ['`files:read` / `files:write`', 'Uploads and attachments'],
            ['`notifications:read` / `notifications:write`', 'Inbox and announcements'],
            ['`activity:read`', 'Activity / audit log'],
            ['`webhooks:manage`', 'Webhook endpoints and deliveries'],
            ['`keys:manage`', 'Create and revoke API keys (cannot be granted to a key by default)'],
            ['`admin`', 'Destructive group/project administration (delete, transfer ownership)'],
          ],
        },
      },
      { p: 'Shortcut scopes: `read` (all `:read`), `write` (all `:read` and `:write`). Missing scope returns `403 insufficient_scope` with the required scope in the error body.' },
    ],
  },
  {
    id: 'oauth',
    title: 'Connecting apps with OAuth',
    blocks: [
      {
        p: 'Third-party apps use OAuth 2.1: authorization code with PKCE (S256), public clients without a secret. Everything can be discovered from `/.well-known/oauth-authorization-server`; the MCP server also has `/.well-known/oauth-protected-resource/api/v1/mcp`, which its `401` responses point to.',
      },
      {
        table: {
          head: ['Step', 'Address'],
          rows: [
            ['Register (RFC 7591)', '`POST /api/v1/oauth/register` with `client_name` and `redirect_uris`. Not needed if your `client_id` is the https URL of a Client ID Metadata Document.'],
            ['Ask the user', '`/oauth/authorize` in the browser, with `response_type=code`, `client_id`, `redirect_uri`, `code_challenge`, `code_challenge_method=S256`, `scope`, `state` and optionally `resource`'],
            ['Get tokens', '`POST /api/v1/oauth/token`, form-encoded, `grant_type=authorization_code` or `refresh_token`'],
            ['Disconnect (RFC 7009)', '`POST /api/v1/oauth/revoke`, form-encoded, `token` and `client_id`'],
          ],
        },
      },
      {
        list: [
          'Scopes are `read` and `write`, and the user can grant `read` when the app asked for `write`. Apps never get `profile:write`, `keys:manage`, `webhooks:manage` or `admin`, so they cannot change your password, create keys, or delete groups and projects.',
          'Access tokens last 1 hour. Every refresh returns a new refresh token, valid for 60 days; reusing an old one ends the connection.',
          'A token requested with the MCP server as `resource` works only there.',
          'Users see and disconnect their apps in Account settings, or with `GET` and `DELETE /oauth/grants`.',
        ],
      },
    ],
  },
  {
    id: 'claude-connector',
    title: 'Connecting Claude',
    blocks: [
      {
        p: 'OurKanban has a connector for Claude: once it is connected, you can ask Claude about your projects, or have it create and move tasks, from any chat. You need an OurKanban account and this address:',
      },
      { code: 'https://twinchainstudiostesting.es/api/v1/mcp', lang: 'text' },
      { h: 'Add the connector' },
      {
        steps: [
          'In Claude on the web, open **Customize**, then **Connectors** (`https://claude.ai/customize/connectors`), and choose **Add custom connector**.',
          'Paste the address above. If Claude asks how to sign in, choose OAuth or **Sign in now**, depending on what it shows. There is no client ID or secret to fill in.',
          'Add it and press **Connect**. OurKanban opens: sign in, choose **Read and write** or **Read only**, and press **Connect**.',
          'In a chat, press **+**, then **Connectors**, and turn it on. Try asking "What projects do I have in OurKanban?".',
        ],
      },
      {
        p: 'On Claude Team and Enterprise plans, an owner first adds the connector in **Organization settings**, then **Connectors**. After that, each member presses **Connect** and signs in with their own OurKanban account. Free Claude plans allow one custom connector. Names in Claude may change slightly over time.',
      },
      { h: 'Claude Code' },
      { p: 'Run this in a terminal, then type `/mcp` inside Claude Code and choose `ourkanban` to sign in:' },
      { code: 'claude mcp add --transport http ourkanban https://twinchainstudiostesting.es/api/v1/mcp', lang: 'bash' },
      { h: 'What Claude can and cannot do' },
      {
        list: [
          'It acts as the user who signed in: it sees what you see, has your permissions in each project, and its changes are recorded in the activity log under your name.',
          'With **Read only** it cannot change anything. With **Read and write** it can also create, edit, move and delete things such as tasks, events and blackboards.',
          'It can never delete or move projects, delete or transfer groups, change your account (username, password, picture, preferences), or manage API keys, connected apps or webhooks. This is on purpose.',
        ],
      },
      { h: 'Disconnect it' },
      {
        p: 'In OurKanban, open Account settings and press **Disconnect** next to Claude under **Connected apps**. Its access stops at once. To change between read only and read and write, disconnect it and connect it again.',
      },
    ],
  },
  {
    id: 'conventions',
    title: 'Conventions',
    blocks: [
      {
        list: [
          '**IDs** are opaque, prefixed strings: `usr_`, `wg_`, `prj_`, `col_`, `tsk_`, `evt_`, `mem_`, `rol_`, `lbl_`, `cmt_`, `bb_`, `el_`, `fil_`, `whk_`, `key_`, `act_`, `job_`, `ntf_`, `thm_`. Never parse them.',
          '**Timestamps** are ISO 8601 in UTC (`2026-12-20T21:05:31Z`). **Dates** without time (task start/end) are `YYYY-MM-DD`.',
          '**PATCH** uses JSON Merge Patch semantics (RFC 7386): send only the fields you want to change; `null` clears a field.',
          '**PUT** replaces a whole sub-resource (e.g. the label set of a task).',
          '**Actions** that are not plain CRUD use a verb sub-path with POST: `POST /tasks/{taskId}/move`, `POST /projects/{projectId}/archive`.',
          '**Enums** are UPPER_SNAKE_CASE strings. Unknown enum values may be added in the future; clients must tolerate them.',
          '**Path parameters** (`{projectId}`, `{taskId}`, ...) are the IDs described above.',
          'Every response carries `X-Request-Id`; include it when reporting problems. It is also stored in the activity log.',
        ],
      },
    ],
  },
  {
    id: 'pagination',
    title: 'Pagination, filtering & sorting',
    blocks: [
      { p: 'All list endpoints are cursor-paginated and return the same envelope:' },
      {
        lang: 'json',
        code: `{
  "data": [ { "id": "tsk_1", "...": "..." } ],
  "nextCursor": "eyJpZCI6InRza18xIn0",
  "hasMore": true,
  "totalCount": 132
}`,
      },
      {
        list: [
          '`limit` (1-200, default 50) and `cursor` page through results. `totalCount` is only computed when you pass `count=true`.',
          '`sort=field` or `sort=-field` (descending). Multiple: `sort=-priority,dueDate`.',
          'Filters are plain query parameters documented per endpoint. Repeat a parameter or use commas for OR: `priority=HIGH,CRITICAL`.',
          'Range filters use suffixes: `dueBefore`, `dueAfter`, `updatedSince`.',
          '`fields=id,title` returns a sparse object; `expand=assignee,column` inlines related objects instead of IDs. Both reduce round trips, which matters for agents with small context windows.',
          '`q=` performs full-text search where supported.',
        ],
      },
    ],
  },
  {
    id: 'errors',
    title: 'Errors',
    blocks: [
      { p: 'Errors use RFC 9457 Problem Details (`application/problem+json`) with a stable machine-readable `code`:' },
      {
        lang: 'json',
        code: `{
  "type": "https://<your-host>/docs/api#errors",
  "title": "Validation failed",
  "status": 422,
  "code": "validation_failed",
  "detail": "title must not be blank",
  "errors": [ { "field": "title", "code": "blank", "message": "must not be blank" } ],
  "requestId": "req_01JF3Q..."
}`,
      },
      {
        table: {
          head: ['Status', 'code', 'When'],
          rows: [
            ['400', '`bad_request`', 'Malformed JSON, unknown parameter, wrong type'],
            ['401', '`unauthenticated`', 'Missing, expired or revoked token'],
            ['403', '`forbidden` / `insufficient_scope`', 'Role permission or key scope missing'],
            ['404', '`not_found`', 'Object does not exist or you cannot see it'],
            ['409', '`conflict`', 'State conflict (e.g. already a member, column not empty)'],
            ['412', '`version_mismatch`', '`If-Match` does not match the current version'],
            ['413', '`payload_too_large`', 'Upload above the size limit'],
            ['415', '`unsupported_media_type`', 'Wrong upload type'],
            ['422', '`validation_failed`', 'Semantically invalid body; see `errors[]`'],
            ['429', '`rate_limited`', 'Too many requests; see `Retry-After`'],
            ['500/503', '`internal_error` / `unavailable`', 'Our fault. Safe to retry idempotent requests.'],
          ],
        },
      },
    ],
  },
  {
    id: 'rate-limits',
    title: 'Rate limits',
    blocks: [
      { p: 'Limits are applied per API key (or per user for session tokens). Every response includes:' },
      {
        list: [
          '`RateLimit-Limit`: requests allowed in the window (600 per minute per API key or user).',
          '`RateLimit-Remaining`: requests left in the window.',
          '`RateLimit-Reset`: seconds until the window resets.',
          'On `429`, wait `Retry-After` seconds. Bulk and batch endpoints count as one request per 25 operations.',
        ],
      },
    ],
  },
  {
    id: 'idempotency',
    title: 'Idempotency & concurrency',
    blocks: [
      {
        p: 'Send `Idempotency-Key: <unique string>` on any POST. If the same key is replayed within 24h with the same body, the original response is returned instead of creating a duplicate. This makes retries safe for flaky networks and for agents that may repeat a tool call.',
      },
      {
        p: 'Mutable objects carry a `version` integer, also exposed as the `ETag` header. Send `If-Match: <version>` on PATCH/DELETE to avoid overwriting someone else\'s change (a teammate dragging the same card in the browser, for example). A stale version returns `412 version_mismatch` with the current object in `current`.',
      },
      {
        p: 'Endpoints flagged dry-run accept `?dryRun=true`: the request is fully validated and permission-checked and returns what would happen, without persisting. Ideal for agents to preview destructive or bulk actions before asking a human to confirm.',
      },
    ],
  },
  {
    id: 'versioning',
    title: 'Versioning & deprecation',
    blocks: [
      {
        list: [
          'The major version lives in the URL (`/api/v1`). Breaking changes only ship in a new major version.',
          'Additive changes (new fields, endpoints, enum values, event types) can ship at any time.',
          'Deprecated endpoints return `Deprecation` and `Sunset` headers at least 6 months before removal, and are listed in `GET /changelog`.',
        ],
      },
    ],
  },
  {
    id: 'webhooks',
    title: 'Webhooks',
    blocks: [
      {
        p: 'Register an HTTPS endpoint to receive events as they happen (`POST /webhooks`). Each delivery is a POST with a JSON body shaped like an activity entry:',
      },
      {
        lang: 'json',
        code: `{
  "id": "dlv_01JF...",
  "event": "task.moved",
  "createdAt": "2026-12-20T21:05:31Z",
  "projectId": "prj_7Hq2",
  "actor": { "type": "USER", "userId": "usr_12", "source": "WEB" },
  "data": { "task": { "id": "tsk_88", "columnId": "col_done" }, "from": { "columnId": "col_doing" } }
}`,
      },
      {
        list: [
          'Signature: `OurKanban-Signature: t=<unix>,v1=<hex HMAC-SHA256 of "t.body" with the webhook secret>`. Reject timestamps older than 5 minutes.',
          'Respond 2xx within 10 s. Failures are retried with exponential backoff for up to 24 h, then the endpoint is disabled and its owner notified.',
          'Deliveries are at-least-once; de-duplicate by `id`.',
          'Subscribe with event patterns: `task.*`, `project.updated`, `*`. Full list: `GET /webhooks/event-types`.',
        ],
      },
    ],
  },
  {
    id: 'realtime',
    title: 'Realtime',
    blocks: [
      {
        p: 'Two ways to receive live changes without polling. The SSE stream emits the same event objects as webhooks; the WebSocket channel is what the web app uses.',
      },
      {
        list: [
          '**Server-Sent Events**: `GET /api/v1/stream?projects=prj_7Hq2,prj_9x&events=task.*`. Plain HTTP, works with curl and most agent runtimes. Supports `Last-Event-ID` for resuming.',
          '**WebSocket (STOMP)**: connect to `/ws`, send a session token in the `Authorization` connect header (API keys are not accepted; use SSE), and subscribe to `/topic/projects/{projectId}/tasks`, `/columns` or `/drawers` (the ordered list, after any change to it), `/events`, `/theme` (`{ activeThemeId }`), `/blackboards` or `/blackboards/live`.',
          'Your own personal space sends `/topic/users/{userId}/personal-space`: `PROJECTS` when the projects you are in change, and `LAYOUT` when you rearrange it in another tab.',
          '`/blackboards` carries saved changes: `ELEMENT_SAVED`, `ELEMENT_DELETED` and `BOARDS_CHANGED` (the list of blackboards). `/blackboards/live` carries what people are doing right now and is never stored: pointers, elements being dragged and text being typed. Publish yours to `/app/blackboard`.',
          'Blackboard events for SSE and webhooks: `blackboard.created`, `blackboard.updated`, `blackboard.deleted`, `blackboard.restored`, and `element.*` for what is on them.',
        ],
      },
    ],
  },
  {
    id: 'themes',
    title: 'Themes',
    blocks: [
      {
        p: 'A theme is a .zip that changes how the board page of a project looks: colours, shapes, fonts, images, animations, and whole scenes with their own scripts behind or in front of the app. There is a working example to start from at `/theme-template.zip`. A single .css file also works.',
      },
      {
        table: {
          head: ['File', 'What it does'],
          rows: [
            ['`theme.json`', 'Optional: `name`, `description`, `mode` (`light` or `dark` to force one), `styles` (list of .css files, in order), `background`, `overlay` and `preview` (paths).'],
            ['`theme.css`', 'Applied to the page after the styles of the app. Without `styles`, every .css in the root is used.'],
            ['`background.html`', 'A page behind the app, as large as the window. The app becomes transparent in front of it.'],
            ['`overlay.html`', 'A transparent page in front of the app, behind menus and dialogs. Clicks go through it.'],
            ['Anything else', 'Images, fonts, .js, videos, 3D models or .wasm that those files use, with relative paths.'],
          ],
        },
      },
      { p: 'Limits: 10 MB (25 MB unpacked), 300 files and 1 MB of CSS per theme, and 50 themes per project.' },
      { h: 'Styles' },
      {
        list: [
          '**Colours** are variables with the form `hue saturation% lightness%`: `--background`, `--foreground`, `--card`, `--popover`, `--primary`, `--secondary`, `--muted`, `--accent`, `--destructive`, `--border`, `--ring`, `--event`, `--assignee`, `--priority-low`, `--priority-medium`, `--priority-high`, most of them with a `-foreground` or `-text` pair, and `--radius`. Set them in `:root`; for one mode only, in `:root:not(.dark)` or `.dark`.',
          '**Parts** have stable names, unlike the classes of the app. Use `[data-part="..."]`: `page`, `top-bar`, `main`, `project-header`, `project-title`, `tabs`, `filters`, `kanban`, `column`, `column-header`, `column-title`, `column-body`, `add-column`, `add-task`, `drawers`, `drawer`, `task`, `task-title`, `task-description`, `task-assignee`, `task-dates`, `calendar`, `calendar-day`, `calendar-task`, `calendar-event`, `timeline`, `timeline-bar`, `blackboard`, `blackboard-grid`, `blackboard-element`, `panel`, `dialog`, `dialog-overlay`.',
          '**State**: `task` has `data-priority`, `data-mine`, `data-selected` and `data-dragging`; `column` has `data-name` and, if it is for finished tasks, `data-done`; `calendar-day` has `data-today`; `blackboard-element` has `data-kind`; and `<html>` has `data-view` (`kanban`, `calendar`, `timeline`, `blackboard` or `split`).',
          'Do not set `transform` on `column` or `task`: dragging uses it. Use `scale`, `rotate` or `translate` instead.',
          'All of CSS works except `@import` and addresses outside the theme.',
        ],
      },
      { h: 'Scenes' },
      { p: '`background.html` and `overlay.html` are normal pages, with canvas, WebGL and any library you include in the zip. They have a `theme` object to follow what happens in the app:' },
      {
        lang: 'js',
        code: `theme.state            // { mode: 'dark', view: 'kanban', reducedMotion: false }
theme.layer            // 'background' or 'overlay'
theme.asset('img/bat.png')            // address of a file, for scripts
await theme.rects('column')           // [{ x, y, width, height }] of every part with that name
const stop = theme.on('task-moved', ({ column, from, done, priority }) => { /* ... */ })`,
      },
      {
        list: [
          'Events: `change` (a new `theme.state`), `pointer` (`{ x, y, down, touch }`), `task-created`, `task-moved`, `task-deleted` (`{ column, done, priority }`, with columns counted from 0), `event-created` and `event-deleted`. They happen whoever makes the change.',
          'In HTML and CSS, relative paths work as usual. In scripts use `theme.asset(path)` or `fetch(path)`. A script that imports other files has to be bundled into one.',
          'Leave the page transparent in the overlay, and do not set `color-scheme`, which makes it opaque.',
          'Respect `theme.state.reducedMotion`: some people get dizzy with movement.',
        ],
      },
      { h: 'What themes can\'t do' },
      {
        list: [
          'Scripts run isolated: they can\'t read or change the app, use the session, call the API or the network, or receive clicks and keys. A script with access to the page could act as anyone who opens the project.',
          'Nothing is loaded from other sites, because CSS that can do it can also send out what people type. Include the files in the zip.',
          'Account settings always have the normal look.',
          'Everyone can turn a theme off for themselves: with the button in the bottom left corner, which themes can\'t hide, in Themes, or by adding `?theme=off` to the address of the board. If a theme hangs the page while it starts, it is off the next time.',
        ],
      },
    ],
  },
  {
    id: 'activity-log',
    title: 'Activity log',
    blocks: [
      {
        p: 'Every state change in OurKanban, whether it comes from the web app, the API, the WebSocket channel, an agent or the system, is recorded as an immutable activity entry. Entries record who did it (`actor`), through what (`source`: `WEB`, `API`, `WEBSOCKET`, `MCP`, `SYSTEM`), which key or OAuth app was used, the request id, and a before/after diff of changed fields.',
      },
      {
        p: 'Read it at project, working-group or user level (`GET /projects/{projectId}/activity`, ...). Members need the `ACTIVITY_VIEW` permission; API keys need `activity:read`. Retention is 365 days, exportable through `POST /projects/{projectId}/exports`.',
      },
    ],
  },
  {
    id: 'export-import',
    title: 'Export & import',
    blocks: [
      {
        p: 'A project can be downloaded as one JSON file and imported into another working group, account or server. In the web app: "Export" in the menu of a project, and "Import" in a working group you lead. With the API:',
      },
      {
        lang: 'bash',
        code: `# 1. Export: poll the job until SUCCEEDED, then download result.file.url
curl -X POST https://<your-host>/api/v1/projects/prj_7Hq2/exports \\
  -H "Authorization: Bearer $OKB_KEY" -H "Content-Type: application/json" -d '{"format":"JSON"}'

# 2. Upload it wherever you want the project
curl -X POST "https://<other-host>/api/v1/files/import?name=project.json" \\
  -H "Authorization: Bearer $OTHER_KEY" -H "Content-Type: application/octet-stream" --data-binary @project.json

# 3. See what it has and who is in it, then import it
curl -X POST "https://<other-host>/api/v1/workgroups/wg_2/imports?dryRun=true" \\
  -H "Authorization: Bearer $OTHER_KEY" -H "Content-Type: application/json" -d '{"fileId":"fil_31","source":"OURKANBAN"}'`,
      },
      { h: 'People' },
      {
        p: 'Nobody needs an account where a project is imported. Each person the file mentions becomes a temporary name (`placeholder: true`), so authors, assignees and comments read as they did. Pass `people` to say which of them are users of the group: the dry run suggests those with the same username, but does not assume it. Later, the leader can give a temporary name, with all it has, to a member: `POST /projects/{projectId}/members/{memberId}/assign`.',
      },
      { h: 'The file' },
      {
        p: 'Objects look as they do in this API. Ids only mean something inside the file; importing gives everything a new one. New fields can be added without changing `format`, so ignore the ones you do not know.',
      },
      {
        lang: 'json',
        code: `{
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
}`,
      },
      {
        list: [
          '`files` holds images, PDFs, attachments and the packages of themes in base64.',
          'Imported themes are checked like an upload and none is active, whichever was. Activate one with `PUT /projects/{projectId}/theme`.',
          'Never in the file: email addresses, API keys, webhooks, the trash, and announcements sent only to some people.',
          'Roles are imported, but nobody gets one because of what a file says: members start with the default ones.',
          'The activity log is only exported if asked for, and never imported.',
          'Values that make no sense are left out and reported in `warnings`; a file that cannot be read fails with `422`.',
          'Files exported before this version (`ourkanban/v1`) can still be imported. At most 10,000 tasks, 10,000 events and 500 people.',
        ],
      },
    ],
  },
  {
    id: 'agents',
    title: 'Using the API with LLM agents',
    blocks: [
      {
        p: 'The API is designed so an LLM agent can operate a project safely with minimal context. Recommended pattern:',
      },
      {
        list: [
          '**Discover**: give the agent the Markdown export of this page (button at the top) or `GET /openapi.json`. Every endpoint has a unique `operationId` (shown next to each endpoint) that maps 1:1 to a tool name.',
          '**Orient** with `GET /projects/{projectId}/snapshot`: one compact call returning columns, drawers, tasks, members, labels and upcoming events, sized for a context window.',
          '**Check permissions** with `GET /projects/{projectId}/members/me` before planning actions; it returns your effective permissions.',
          '**Preview** with `?dryRun=true`, then **act** with an `Idempotency-Key` so retries never duplicate work.',
          '**Attribute**: send `OurKanban-Agent: <agent name>/<version>` and optionally `OurKanban-Agent-Reason: <short why>`. Both are stored in the activity log so humans can see what the agent did and why.',
          '**Batch** related changes with `POST /batch` (up to 50 operations, optionally atomic).',
          '**Stay scoped**: create a dedicated API key restricted to one project and only the scopes the agent needs.',
        ],
      },
      { h: 'Sending files' },
      {
        p: 'A tool call can only carry text, so to send a .zip, an image, a PDF or a project to import: call `createUpload` with the file `name`, send the bytes to the `uploadUrl` it returns (`curl -T theme.zip "<uploadUrl>"`), and pass the `id` of the answer as `fileId` to `createTheme`, `attachToTask`, `createBlackboardElement` or `importProject`. The address works once, for 15 minutes, and needs no token. An agent that cannot make HTTP requests can use `uploadFile` with a public `url`, or with `content` in Base64 for small files.',
      },
      { h: 'MCP server' },
      {
        p: 'OurKanban also exposes a Model Context Protocol server at `/api/v1/mcp` (Streamable HTTP transport). It publishes the same operations as MCP tools (named after `operationId`) and authenticates with OAuth or an API key. To use it from Claude, follow the "Connecting Claude" guide on this page. Clients without OAuth can send an API key:',
      },
      {
        lang: 'json',
        code: `{
  "mcpServers": {
    "ourkanban": {
      "type": "http",
      "url": "https://<your-host>/api/v1/mcp",
      "headers": { "Authorization": "Bearer okb_live_..." }
    }
  }
}`,
      },
    ],
  },
]
