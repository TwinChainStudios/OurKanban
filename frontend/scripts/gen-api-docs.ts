// Regenerates docs/api/reference.md and docs/api/openapi.json from the spec
// that powers the /docs/api page. Run with Node >= 22.6:
//   npm run docs:api
import { writeFileSync } from 'node:fs'
import { apiSpec } from '../src/pages/docs/api/spec.ts'
import { specToMarkdown, specToOpenApi } from '../src/pages/docs/api/export.ts'

const out = new URL('../../docs/api/', import.meta.url)
writeFileSync(new URL('reference.md', out), specToMarkdown(apiSpec) + '\n')
writeFileSync(new URL('openapi.json', out), JSON.stringify(specToOpenApi(apiSpec), null, 2) + '\n')
console.log('docs/api/reference.md and docs/api/openapi.json written')
// The backend serves the same spec at /api/v1/openapi.json and builds its MCP tools from it.
writeFileSync(new URL('../../src/main/resources/api/openapi.json', import.meta.url), JSON.stringify(specToOpenApi(apiSpec), null, 2) + '\n')
