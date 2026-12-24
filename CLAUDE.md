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

## Checks

- Backend: `mvn -B verify` (H2 in memory, no setup needed)
- Frontend: `npm run build` and `npm run lint` in `frontend/`
