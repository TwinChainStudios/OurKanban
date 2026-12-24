# OurKanban

Spring Boot backend (`src/`), React frontend (`frontend/`), nginx (`nginx/`). Merging to `main` deploys to production.

## Everything stays in step

What can be done in one place can be done in all of them. A change to what the web app can do is finished only when, in the same pull request, it is also in:

1. **The public API**: `/api/v1`, in `com.twinchainstudios.ourkanban.api`.
2. **The connector** (MCP server): its tools are built from the spec, so every field and parameter an endpoint takes has to be in `body` or `params` there. If a tool would need to send or return a file, use `fileId` and signed links.
3. **The docs**: `frontend/src/pages/docs/api/` (`endpoints.ts`, `models.ts`, `guides.ts`), then `npm run docs:api` in `frontend/`. Never edit the generated files (`docs/api/reference.md`, `docs/api/openapi.json`, `src/main/resources/api/openapi.json`) by hand.
4. **The changelog and version**: `MetaController` and `spec.ts`.
5. **Export and import**, for new project content: see `docs/api/README.md`.

The same goes the other way: renaming or removing something removes it everywhere.

`ApiParityTest` and a CI step check most of this. When `ApiParityTest` asks for the counterpart of a new web endpoint, add it to the API; list it as web-only just for things that make no sense outside a browser, with the reason.

Design decisions of the API are in `docs/api/README.md`.

### The exception: what the connector must not do

Decided by the owner of the project. It is not a gap, so do not "fix" it. Apps connected with OAuth, such as Claude, cannot:

- delete or move projects, or delete or transfer groups (`admin`)
- change the account: username, password, profile picture, preferences, sessions, deletion (`profile:write`, `admin`)
- manage API keys, connected apps or webhooks (`keys:manage`, `webhooks:manage`)

These are still in the API and its docs, for API keys that were given those scopes. The limit is `Scopes.expandForApp`, and `ApiParityTest.connectedAppsCannotDoTheseOnPurpose` has the exact list. Change it only if the owner asks for it in so many words.

## Checks

- Backend: `mvn -B verify` (H2 in memory, no setup needed)
- Frontend: `npm run build` and `npm run lint` in `frontend/`
