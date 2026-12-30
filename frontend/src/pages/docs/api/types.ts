// Shared types for the OurKanban public API specification.
// The spec is plain data so it can be rendered by the docs page, exported as
// Markdown / JSON for LLM agents, and later turned into an OpenAPI document.

export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

export interface Field {
  name: string
  type: string
  description: string
  required?: boolean
  /** Only for parameters: where the parameter lives. */
  in?: 'query' | 'header' | 'path'
}

export type EndpointFlag =
  | 'idempotent' // honours the Idempotency-Key header
  | 'dry-run' // supports ?dryRun=true
  | 'async' // returns 202 + a Job
  | 'bulk' // operates on many objects
  | 'paginated' // returns a cursor-paginated list
  | 'concurrency' // requires If-Match (optimistic locking)

export interface Endpoint {
  id: string
  method: HttpMethod
  path: string
  summary: string
  description?: string
  /** Scope an API key needs. "public" means no authentication. */
  scope: string
  params?: Field[]
  body?: Field[]
  bodyExample?: unknown
  /** Status code of a successful response. */
  status?: number
  /** Model name or short description of the response body. */
  returns?: string
  responseExample?: unknown
  flags?: EndpointFlag[]
}

export interface Resource {
  id: string
  name: string
  description: string
  endpoints: Endpoint[]
}

export interface Model {
  name: string
  description: string
  fields: Field[]
  example?: unknown
}

export type GuideBlock =
  | { p: string }
  | { h: string }
  | { list: string[] }
  | { steps: string[] } // numbered
  | { code: string; lang?: string }
  | { table: { head: string[]; rows: string[][] } }

export interface Guide {
  id: string
  title: string
  blocks: GuideBlock[]
}

export interface ApiSpec {
  title: string
  version: string
  status: string
  baseUrl: string
  guides: Guide[]
  models: Model[]
  resources: Resource[]
}

// ---------- tiny helpers to keep the spec readable ----------

export const f = (name: string, type: string, description: string, required = false): Field => ({
  name,
  type,
  description,
  required,
})

export const q = (name: string, type: string, description: string, required = false): Field => ({
  name,
  type,
  description,
  required,
  in: 'query',
})

export const h = (name: string, type: string, description: string, required = false): Field => ({
  name,
  type,
  description,
  required,
  in: 'header',
})

/** Standard parameters for every cursor-paginated list endpoint. */
export const listParams: Field[] = [
  q('limit', 'integer', 'Page size, 1-200. Default 50.'),
  q('cursor', 'string', 'Opaque cursor from the previous page (`nextCursor`).'),
  q('sort', 'string', 'Sort field, prefix with `-` for descending. e.g. `-updatedAt`.'),
  q('fields', 'string', 'Comma-separated sparse fieldset, e.g. `id,title,priority`.'),
  q('expand', 'string', 'Comma-separated relations to inline, e.g. `assignee,column`.'),
]

export const ifMatch = h('If-Match', 'string', 'Current `version` (ETag) of the object. Mismatch returns 412.')
export const dryRun = q('dryRun', 'boolean', 'Validate and return the would-be result without persisting.')
