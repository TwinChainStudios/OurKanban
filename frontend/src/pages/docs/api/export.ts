// Turns the spec into Markdown (for LLM context / docs in the repo) and
// into an OpenAPI 3.1 document. Plain functions, no React, so they also run in Node.
import type { ApiSpec, Endpoint, Field, GuideBlock } from './types.ts'

const pathParams = (path: string) => [...path.matchAll(/\{(\w+)\}/g)].map((m) => m[1])

const fieldRows = (fields: Field[]) =>
  fields.map((x) => `| \`${x.name}\` | ${x.in ?? 'body'} | ${x.type} | ${x.required ? 'yes' : ''} | ${x.description} |`)

function blockToMd(b: GuideBlock): string {
  if ('p' in b) return b.p
  if ('h' in b) return `### ${b.h}`
  if ('steps' in b) return b.steps.map((x, i) => `${i + 1}. ${x}`).join('\n')
  if ('list' in b) return b.list.map((i) => `- ${i}`).join('\n')
  if ('code' in b) return '```' + (b.lang ?? '') + '\n' + b.code + '\n```'
  return [`| ${b.table.head.join(' | ')} |`, `| ${b.table.head.map(() => '---').join(' | ')} |`, ...b.table.rows.map((r) => `| ${r.join(' | ')} |`)].join('\n')
}

function endpointToMd(e: Endpoint): string {
  const out = [`#### \`${e.method} ${e.path}\``, '', `**${e.summary}**  `, `operationId: \`${e.id}\` · scope: \`${e.scope}\`${e.flags?.length ? ' · ' + e.flags.join(', ') : ''}`]
  if (e.description) out.push('', e.description)
  const params: Field[] = [
    ...pathParams(e.path).map((n) => ({ name: n, type: 'string', description: 'ID', required: true, in: 'path' as const })),
    ...(e.params ?? []),
    ...(e.body ?? []),
  ]
  if (params.length) out.push('', '| Name | In | Type | Required | Description |', '| --- | --- | --- | --- | --- |', ...fieldRows(params))
  if (e.bodyExample) out.push('', 'Request example:', '```json', JSON.stringify(e.bodyExample, null, 2), '```')
  out.push('', `Returns: \`${e.status ?? 200}\`${e.returns ? ' ' + e.returns : ''}`)
  if (e.responseExample) out.push('```json', JSON.stringify(e.responseExample, null, 2), '```')
  return out.join('\n')
}

export function specToMarkdown(spec: ApiSpec): string {
  const out: string[] = [
    `# ${spec.title} ${spec.version}`,
    '',
    `> ${spec.status}`,
    '',
    `Base URL: \`${spec.baseUrl}\`. All paths below are relative to it.`,
    '',
  ]
  for (const g of spec.guides) out.push(`## ${g.title}`, '', ...g.blocks.map((b) => blockToMd(b) + '\n'))
  out.push('## Models', '')
  for (const m of spec.models) {
    out.push(`### ${m.name}`, '', m.description, '', '| Field | Type | Description |', '| --- | --- | --- |', ...m.fields.map((x) => `| \`${x.name}\` | ${x.type} | ${x.description} |`), '')
    if (m.example) out.push('```json', JSON.stringify(m.example, null, 2), '```', '')
  }
  out.push('## Endpoints', '')
  for (const r of spec.resources) out.push(`### ${r.name}`, '', r.description, '', ...r.endpoints.map((e) => endpointToMd(e) + '\n'))
  return out.join('\n')
}

const jsonType = (t: string): Record<string, unknown> => {
  const base = t.replace(/ \| null$/, '').trim()
  if (base.endsWith('[]')) return { type: 'array', items: jsonType(base.slice(0, -2)) }
  const map: Record<string, Record<string, unknown>> = {
    string: { type: 'string' },
    integer: { type: 'integer' },
    number: { type: 'number' },
    boolean: { type: 'boolean' },
    object: { type: 'object' },
    date: { type: 'string', format: 'date' },
    datetime: { type: 'string', format: 'date-time' },
    binary: { type: 'string', format: 'binary' },
  }
  return map[base] ?? (/^[A-Z]/.test(base) ? { $ref: `#/components/schemas/${base}` } : {})
}

export function specToOpenApi(spec: ApiSpec): Record<string, unknown> {
  const paths: Record<string, Record<string, unknown>> = {}
  for (const r of spec.resources) {
    for (const e of r.endpoints) {
      const parameters = [
        ...pathParams(e.path).map((n) => ({ name: n, in: 'path', required: true, schema: { type: 'string' } })),
        ...(e.params ?? []).map((p) => ({ name: p.name, in: p.in ?? 'query', required: !!p.required, description: p.description, schema: jsonType(p.type) })),
      ]
      const op: Record<string, unknown> = {
        operationId: e.id,
        summary: e.summary,
        description: e.description,
        tags: [r.name],
        parameters,
        security: e.scope === 'public' ? [] : [{ bearer: [e.scope] }],
        'x-flags': e.flags,
        responses: { [String(e.status ?? 200)]: { description: e.returns ?? 'OK', ...(e.responseExample ? { content: { 'application/json': { example: e.responseExample } } } : {}) }, default: { $ref: '#/components/responses/Problem' } },
      }
      if (e.body) {
        op.requestBody = {
          content: {
            'application/json': {
              schema: { type: 'object', required: e.body.filter((b) => b.required).map((b) => b.name), properties: Object.fromEntries(e.body.map((b) => [b.name, { ...jsonType(b.type), description: b.description }])) },
              ...(e.bodyExample ? { example: e.bodyExample } : {}),
            },
          },
        }
      }
      ;(paths[e.path] ??= {})[e.method.toLowerCase()] = op
    }
  }
  return {
    openapi: '3.1.0',
    info: { title: spec.title, version: spec.version, description: spec.status },
    servers: [{ url: spec.baseUrl }],
    components: {
      securitySchemes: { bearer: { type: 'http', scheme: 'bearer', description: 'API key (okb_live_...), OAuth access token or session JWT.' } },
      responses: { Problem: { description: 'RFC 9457 problem details', content: { 'application/problem+json': { schema: { type: 'object' } } } } },
      schemas: Object.fromEntries(
        spec.models.map((m) => [m.name, { type: 'object', description: m.description, properties: Object.fromEntries(m.fields.map((x) => [x.name, { ...jsonType(x.type), description: x.description }])), ...(m.example ? { example: m.example } : {}) }]),
      ),
    },
    paths,
  }
}
