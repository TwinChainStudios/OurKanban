# OurKanban public API (v1) — design

Status: **design preview**. This folder holds the contract of the public API; the endpoints are not implemented yet.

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
