# OurKanban public API (v1) — design

Status: **implemented**. Every endpoint in `openapi.json` is served at `/api/v1` by the backend (`com.twinchainstudios.ourkanban.api`). The spec is generated from `frontend/src/pages/docs/api/` with `npm run docs:api`, which also refreshes `src/main/resources/api/openapi.json` (served at `/api/v1/openapi.json` and used to build the MCP tools).

Implementation notes:
- Restored tasks, events and elements get a new id; the response carries `restoredFromId`.
- Account deletion has a 7-day grace period; `POST /me/cancel-deletion` cancels it.
- **Everything stays in step**: a change to what the web app can do goes, in the same pull request, into `/api/v1`, the MCP tools and these docs. `ApiParityTest` fails when a web endpoint has no counterpart, when an endpoint is missing from the spec, or when its body, parameters or scope are not documented. CI also fails when the generated files are old.
- **One exception, on purpose**: connected apps (OAuth, so also the Claude connector) can never delete or move projects and groups, change the account, or manage keys and webhooks. `CLAUDE.md` and `ApiParityTest` have the list. Do not add them.
- Uploads are limited to 20 MB (the nginx and Spring multipart limits), except `/files/import` and `/files/uploads/{token}`, which take 95 MB as a raw body and have their own nginx locations.
- MCP tools can't carry files, so `UploadLinks` gives out one-time addresses (`POST /files/uploads`). The address is the only credential: it is stored hashed, lasts 15 minutes, uploads one file as whoever asked for it, and stops working if their key or app is revoked.
- Exporting and importing lives in `api/transfer`: `ProjectExporter` writes the file, `ProjectFile` is its shape, `ProjectImporter` creates a project from one, and `ProjectTransfer` puts them together (also to duplicate projects). The file is not trusted. A new kind of project content has to be added to all three, and to `ProjectTransferTest`, which checks that nothing is lost.
- A temporary name from an import is a `ProjectMember` without a user (`isPlaceholder()`), so `getUser()` can be null. `TemporaryNames` passes everything it has to a real member; a new reference to members has to be added there.
- A project has one or more blackboards, one of them main. `/projects/{id}/blackboard...` always means the main one; `/projects/{id}/blackboards/{blackboardId}...` addresses any. Boards can contain each other, so responses only ever carry the ids of nested boards (`childBlackboardIds`, `reference`), and `/preview` stops after one level.
- Drawers (`TaskDrawer`, `/projects/{id}/drawers`) are sets of tasks for sprints. A task points at one with `drawerId`, or at none, and always keeps its column, so drawers never hide a task from clients that don't know them. Deleting a drawer only releases its tasks. They use the `COLUMN_MANAGE` permission; putting a task in one needs `TASK_EDIT`. `TaskDrawerService` makes the changes for both the web app and the API.
- `createdAt` and `updatedAt` of groups, projects, members, tasks and events live in the core tables (`Timestamped`). Rows older than those columns are filled from the activity log at startup (`TimestampBackfill`) and stay `null` when it has nothing about them.
- Tasks support one assignee for now (`assigneeIds` accepts at most one id).
- OAuth 2.1 (`OAuthController`, `OAuthService`, `OAuthClients`, `OAuthTokenFilter`) lets apps such as Claude connect to the MCP server. Clients register themselves (DCR) or use a metadata document URL (CIMD); all are public clients with PKCE. The consent screen is the web app's `/oauth/authorize`. nginx must route `/.well-known/` to the backend, and `app.frontend-url` / `app.frontend-url-www` must be the public addresses, because they are the issuer and resource names.
- Project themes (`ThemesController`, `ThemeOps`): the zip lives in the database (`project_theme_packages`), so it goes away with its project. `ThemePackage` checks uploads. `ThemeCss` refuses CSS that loads anything from outside, which the page's Content-Security-Policy can't do because images may come from any site. HTML and scripts only run in `/theme-frame.html`, whose own policy in `nginx.conf` leaves them without origin or network. The example in `docs/theme-example` is published as `frontend/public/theme-template.zip`; after changing it, run `zip -rX ../../frontend/public/theme-template.zip .` inside it.
- Actions taken in the web app (REST and WebSocket) are written to the same activity log with `source: WEB`.

| File | What it is |
| --- | --- |
| [`reference.md`](reference.md) | Full reference: guides, models and every endpoint. Also the best file to give an LLM. |
| [`openapi.json`](openapi.json) | OpenAPI 3.1 document generated from the same source. |
| `/docs/api` in the web app | Public, searchable docs page with "Copy as Markdown" and OpenAPI download. |

Single source of truth: `frontend/src/pages/docs/api/` (`guides.ts`, `models.ts`, `endpoints.ts`). Edit those, then run `npm run docs:api` in `frontend/` (Node ≥ 22.6) to regenerate the two files above.

## Design decisions

- **One API for everyone.** The web app, scripts, third-party apps and LLM agents use the same `/api/v1` endpoints. The current `/api/...` endpoints stay until the web app migrates.
- **Resource-oriented REST + JSON**, camelCase, verb sub-paths (`POST /tasks/{id}/move`) for actions that are not CRUD.
- **Opaque prefixed string IDs** (`prj_`, `tsk_`, ...) instead of raw database longs: self-describing for agents and lets us change storage later.
- **Auth:** personal API keys (`okb_live_...`) with scopes and optional project / working-group / IP restrictions; OAuth 2.1 + PKCE for third-party apps; existing session JWTs keep working. Effective permission = key scopes ∩ project role permissions.
- **Safety for automation:** `Idempotency-Key` on POST, `If-Match` optimistic locking (uses the existing `version` columns), `?dryRun=true` previews, `/batch` with optional atomicity, trash with 30-day restore.
- **Agent-friendly:** stable `operationId` per endpoint (→ tool names), `/projects/{id}/snapshot` compact board view, `/members/me` effective permissions, `OurKanban-Agent` attribution headers, an MCP server at `/api/v1/mcp`, and Markdown/OpenAPI exports.
- **Everything is an event.** Every change (web, API, WebSocket, MCP, system) writes an immutable `ActivityEntry` with actor, source, key id, request id and a field diff. The same object feeds the activity log endpoints, webhooks, the SSE stream and the existing STOMP topics.
- **Errors** follow RFC 9457 problem details with a stable `code`; rate limits use the IETF `RateLimit-*` headers.

## Beyond today's app

The design deliberately covers features the app does not have yet, so the API will not need breaking changes when they arrive: labels, comments with mentions and reactions, checklists, task dependencies, watchers, multiple assignees, custom fields, WIP limits, archive/trash, recurring events with RSVP and ICS feeds, custom roles, announcements to roles, templates, duplication, import/export (JSON, CSV, Trello, Jira), project stats, global search, webhooks, SSE and jobs.

## Suggested implementation order

1. API keys (model, hashing, scopes) + `ApiKeyAuthenticationFilter`, `/auth/whoami`.
2. Activity log (entity + a single `ActivityRecorder` called from services, so web and API actions are both logged).
3. `/api/v1` controllers for what exists today: workgroups, projects, members, columns, tasks, events, blackboard, files.
4. Cross-cutting: problem details handler, cursor pagination, idempotency store, `If-Match`, rate-limit headers.
5. Snapshot, search, batch, webhooks + SSE, then MCP server (wrapping the same services).
6. New domain features (labels, comments, checklists, ...) as the app grows.
